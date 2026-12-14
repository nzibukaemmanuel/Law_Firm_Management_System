package rw.lexora.calendar;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import rw.lexora.identity.domain.User;
import rw.lexora.notification.ReminderService;
import rw.lexora.support.ApiTestBase;

class RemindersAndNotificationsIntegrationTest extends ApiTestBase {
    @Autowired ReminderService reminders;

    @Test
    void reminderIsCreatedOnceForUpcomingEventAndDueTask() throws Exception {
        User me = user("LAWYER");
        String t = token(me);
        String first = "Rem" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        String matter = createMatter(t, createClient(t, first, "Case"), "Reminder matter");
        mvc.perform(as(post("/api/v1/calendar/events"), t).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'eventType':'HEARING','title':'x','matterId':'%s','startsAt':'%s'}"
                        .formatted(matter, Instant.now().plus(5, ChronoUnit.HOURS))))).andExpect(status().isCreated());
        mvc.perform(as(post("/api/v1/tasks"), t).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'title':'t','assigneeId':'%s','dueDate':'%s'}".formatted(me.getId(), LocalDate.now()))))
                .andExpect(status().isCreated());

        reminders.runOnce();
        mvc.perform(as(get("/api/v1/notifications"), t)).andExpect(jsonPath("$.data.unread").value(2));
        Assertions.assertEquals(0, reminders.runOnce(), "a second run must not repeat reminders");
        mvc.perform(as(get("/api/v1/notifications"), t)).andExpect(jsonPath("$.data.unread").value(2));
    }

    @Test
    void notificationsAreOwnedByTheirRecipient() throws Exception {
        User a = user("LAWYER");
        User b = user("LAWYER");
        jdbc.update("insert into notifications (user_id, kind, title) values (?, 'TEST', 'For A')", a.getId());
        String at = token(a);
        String bt = token(b);
        MvcResult inbox = mvc.perform(as(get("/api/v1/notifications"), at)).andExpect(jsonPath("$.data.unread").value(1)).andReturn();
        String id = read(inbox, "$.data.items[0].id");
        mvc.perform(as(get("/api/v1/notifications"), bt)).andExpect(jsonPath("$.data.items.length()").value(0));
        mvc.perform(as(post("/api/v1/notifications/" + id + "/read"), bt)).andExpect(status().isOk());
        mvc.perform(as(get("/api/v1/notifications"), at)).andExpect(jsonPath("$.data.unread").value(1));
        mvc.perform(as(post("/api/v1/notifications/" + id + "/read"), at)).andExpect(status().isOk());
        mvc.perform(as(get("/api/v1/notifications"), at)).andExpect(jsonPath("$.data.unread").value(0));
        mvc.perform(get("/api/v1/notifications")).andExpect(status().isUnauthorized());
    }

    @Test
    void dashboardShowsMyTasksAndUpcomingEvents() throws Exception {
        User me = user("LAWYER");
        String t = token(me);
        mvc.perform(as(post("/api/v1/tasks"), t).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'title':'t','assigneeId':'%s','dueDate':'%s'}".formatted(me.getId(), LocalDate.now().minusDays(1)))))
                .andExpect(status().isCreated());
        mvc.perform(as(post("/api/v1/calendar/events"), t).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'eventType':'APPOINTMENT','title':'Client call','startsAt':'%s'}"
                        .formatted(Instant.now().plus(3, ChronoUnit.HOURS))))).andExpect(status().isCreated());
        mvc.perform(as(get("/api/v1/dashboard"), t)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.myTasks.open").value(1)).andExpect(jsonPath("$.data.myTasks.overdue").value(1))
                .andExpect(jsonPath("$.data.upcoming.length()").value(1));
    }
}
