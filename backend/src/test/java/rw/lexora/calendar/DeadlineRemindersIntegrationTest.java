package rw.lexora.calendar;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import rw.lexora.identity.domain.User;
import rw.lexora.notification.ReminderService;
import rw.lexora.support.ApiTestBase;

/** Hearings and deadlines are reminded in steps and escalated when missed; tasks left overdue are escalated. */
class DeadlineRemindersIntegrationTest extends ApiTestBase {
    @Autowired ReminderService reminders;

    private String matter(String token) throws Exception {
        return createMatter(token, createClient(token, "Dl" + UUID.randomUUID().toString().replace("-", "").substring(0, 8), "Case"), "Deadline matter");
    }

    private String event(String token, String type, String matter, Instant at) throws Exception {
        String m = matter == null ? "" : ",'matterId':'%s'".formatted(matter);
        return read(mvc.perform(as(post("/api/v1/calendar/events"), token).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'eventType':'%s','title':'Filing for %s'%s,'startsAt':'%s'}".formatted(type, UUID.randomUUID(), m, at))))
                .andExpect(status().isCreated()).andReturn(), "$.data.id");
    }

    private long told(User u, String kind) {
        return jdbc.queryForObject("select count(*) from notifications where user_id = ? and kind = ?", Long.class, u.getId(), kind);
    }

    private void startsIn(String event, String interval) {
        jdbc.update("update calendar_events set starts_at = now() + ?::interval where id = ?::uuid", interval, event);
    }
    @Test
    void aHearingIsRemindedAtEachStepOnce() throws Exception {
        User me = user("LAWYER");
        String t = token(me);
        String e = event(t, "HEARING", matter(t), Instant.now().plus(6, ChronoUnit.DAYS));
        reminders.runOnce();
        Assertions.assertEquals(1, told(me, "EVENT_REMINDER"));
        reminders.runOnce();
        Assertions.assertEquals(1, told(me, "EVENT_REMINDER"), "the same step is not repeated");
        startsIn(e, "2 days");
        reminders.runOnce();
        Assertions.assertEquals(2, told(me, "EVENT_REMINDER"));
        startsIn(e, "5 hours");
        reminders.runOnce();
        Assertions.assertEquals(3, told(me, "EVENT_REMINDER"));
        reminders.runOnce();
        Assertions.assertEquals(3, told(me, "EVENT_REMINDER"));
    }
    @Test
    void anEventCreatedLateSkipsTheStepsThatHavePassed() throws Exception {
        User me = user("LAWYER");
        String t = token(me);
        event(t, "DEADLINE", matter(t), Instant.now().plus(2, ChronoUnit.DAYS));
        reminders.runOnce();
        Assertions.assertEquals(1, told(me, "EVENT_REMINDER"));
    }

    @Test
    void anAppointmentFarAheadIsNotRemindedYet() throws Exception {
        User me = user("LAWYER");
        String t = token(me);
        event(t, "APPOINTMENT", null, Instant.now().plus(6, ChronoUnit.DAYS));
        reminders.runOnce();
        Assertions.assertEquals(0, told(me, "EVENT_REMINDER"));
    }

    @Test
    void theMatterTeamIsRemindedToo() throws Exception {
        User lead = user("LAWYER");
        User support = user("LAWYER");
        String t = token(lead);
        String m = matter(t);
        jdbc.update("insert into matter_assignments (matter_id, user_id, role) values (?::uuid, ?, 'SUPPORTING')", m, support.getId());
        event(t, "HEARING", m, Instant.now().plus(2, ChronoUnit.DAYS));
        reminders.runOnce();
        Assertions.assertEquals(1, told(lead, "EVENT_REMINDER"));
        Assertions.assertEquals(1, told(support, "EVENT_REMINDER"));
    }
    @Test
    void reschedulingStartsTheStepsAgain() throws Exception {
        User me = user("LAWYER");
        String t = token(me);
        String e = event(t, "HEARING", matter(t), Instant.now().plus(5, ChronoUnit.HOURS));
        reminders.runOnce();
        Assertions.assertEquals(1, told(me, "EVENT_REMINDER"));
        mvc.perform(as(post("/api/v1/calendar/events/" + e + "/reschedule"), t).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'startsAt':'%s','reason':'Court moved it'}".formatted(Instant.now().plus(6, ChronoUnit.DAYS))))).andExpect(status().isOk());
        reminders.runOnce();
        Assertions.assertEquals(2, told(me, "EVENT_REMINDER"));
    }

    @Test
    void aMissedHearingIsEscalatedToThePartnersOnce() throws Exception {
        User me = user("LAWYER");
        User partner = user("MANAGING_PARTNER");
        String t = token(me);
        String e = event(t, "HEARING", matter(t), Instant.now().plus(5, ChronoUnit.DAYS));
        startsIn(e, "-3 hours");
        reminders.runOnce();
        Assertions.assertEquals(1, told(me, "EVENT_MISSED"));
        Assertions.assertEquals(1, told(partner, "EVENT_MISSED"));
        reminders.runOnce();
        Assertions.assertEquals(1, told(partner, "EVENT_MISSED"));
    }

    @Test
    void aCompletedHearingIsNotEscalated() throws Exception {
        User me = user("LAWYER");
        String t = token(me);
        String e = event(t, "HEARING", matter(t), Instant.now().plus(5, ChronoUnit.DAYS));
        startsIn(e, "-3 hours");
        jdbc.update("update calendar_events set status = 'COMPLETED' where id = ?::uuid", e);
        reminders.runOnce();
        Assertions.assertEquals(0, told(me, "EVENT_MISSED"));
    }
    @Test
    void aTaskTwoDaysOverdueIsToldToTheLeadAndTheCreatorNotTheAssignee() throws Exception {
        User lead = user("LAWYER");
        User assignee = user("LAWYER");
        String t = token(lead);
        String m = matter(t);
        jdbc.update("insert into matter_assignments (matter_id, user_id, role) values (?::uuid, ?, 'SUPPORTING')", m, assignee.getId());
        String task = read(mvc.perform(as(post("/api/v1/tasks"), t).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'title':'File the reply','matterId':'%s','assigneeId':'%s','dueDate':'%s'}".formatted(m, assignee.getId(), java.time.LocalDate.now()))))
                .andExpect(status().isCreated()).andReturn(), "$.data.id");
        jdbc.update("update tasks set due_date = current_date - 3 where id = ?::uuid", task);
        reminders.runOnce();
        Assertions.assertEquals(1, told(lead, "TASK_OVERDUE"));
        Assertions.assertEquals(0, told(assignee, "TASK_OVERDUE"));
        reminders.runOnce();
        Assertions.assertEquals(1, told(lead, "TASK_OVERDUE"), "once per due date");
    }
}
