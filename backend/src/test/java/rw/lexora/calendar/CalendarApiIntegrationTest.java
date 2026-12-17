package rw.lexora.calendar;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import rw.lexora.identity.domain.User;
import rw.lexora.support.ApiTestBase;

class CalendarApiIntegrationTest extends ApiTestBase {
    private String name() { return "Cal" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private String when(long hours) { return Instant.now().plus(hours, ChronoUnit.HOURS).toString(); }

    private String event(String type, String matterId, String attendee, long hours) {
        return json("{'eventType':'%s','title':'Hearing prep','startsAt':'%s',%s'attendeeIds':[%s]}".formatted(type,
                when(hours), matterId == null ? "" : "'matterId':'" + matterId + "',", attendee == null ? "" : "'" + attendee + "'"));
    }

    private MvcResult create(String token, String body) throws Exception {
        return mvc.perform(as(post("/api/v1/calendar/events"), token).contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn();
    }

    @Test
    void lawyerSchedulesHearingOnOwnMatterAndColleagueOnMatterSeesIt() throws Exception {
        User lead = user("LAWYER");
        User support = user("LAWYER");
        String t = token(lead);
        String matter = createMatter(t, createClient(t, name(), "Hear"), "Hearing matter");
        mvc.perform(as(put("/api/v1/matters/" + matter + "/lawyers"), t).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'leadUserId':'%s','supportingUserIds':['%s']}".formatted(lead.getId(), support.getId()))))
                .andExpect(status().isOk());

        MvcResult r = create(t, event("HEARING", matter, support.getId().toString(), 48));
        org.junit.jupiter.api.Assertions.assertEquals(201, r.getResponse().getStatus());
        String id = read(r, "$.data.id");

        String st = token(support);
        mvc.perform(as(get("/api/v1/calendar/events/" + id), st)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eventType").value("HEARING"))
                .andExpect(jsonPath("$.data.canEdit").value(true));
        // two notifications: being assigned to the matter, then being added to the hearing (newest first)
        mvc.perform(as(get("/api/v1/notifications"), st)).andExpect(jsonPath("$.data.unread").value(2))
                .andExpect(jsonPath("$.data.items[0].kind").value("EVENT_ADDED"))
                .andExpect(jsonPath("$.data.items[1].kind").value("MATTER_ASSIGNED"));
    }

    @Test
    void listCarriesAttendeesAndPermissionsPerEvent() throws Exception {
        User lead = user("LAWYER");
        User support = user("LAWYER");
        String t = token(lead);
        String matter = createMatter(t, createClient(t, name(), "List"), "List matter");
        mvc.perform(as(put("/api/v1/matters/" + matter + "/lawyers"), t).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'leadUserId':'%s','supportingUserIds':['%s']}".formatted(lead.getId(), support.getId()))))
                .andExpect(status().isOk());
        String withGuest = read(create(t, event("HEARING", matter, support.getId().toString(), 30)), "$.data.id");
        String alone = read(create(t, event("DEADLINE", matter, null, 40)), "$.data.id");
        String guestName = read(mvc.perform(as(get("/api/v1/calendar/events/" + withGuest), t)).andReturn(),
                "$.data.attendees[0].name");

        // The list fills attendees for all events at once; each event must still get only its own.
        mvc.perform(as(get("/api/v1/calendar/events?matterId=" + matter), t)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[?(@.id=='%s')].attendees[0].id".formatted(withGuest)).value(support.getId().toString()))
                .andExpect(jsonPath("$.data[?(@.id=='%s')].attendees[0].name".formatted(withGuest)).value(guestName))
                .andExpect(jsonPath("$.data[?(@.id=='%s')].attendees[0]".formatted(alone)).doesNotExist())
                .andExpect(jsonPath("$.data[?(@.id=='%s')].canEdit".formatted(alone)).value(true));
    }

    @Test
    void hearingsAndDeadlinesNeedAMatter() throws Exception {
        String t = token(user("LAWYER"));
        MvcResult r = create(t, event("HEARING", null, null, 24));
        org.junit.jupiter.api.Assertions.assertEquals(400, r.getResponse().getStatus());
        org.junit.jupiter.api.Assertions.assertEquals("MATTER_REQUIRED", read(r, "$.error.code"));
    }

    @Test
    void lawyerCannotScheduleOnOrSeeSomeoneElsesMatter() throws Exception {
        String owner = token(user("LAWYER"));
        String other = token(user("LAWYER"));
        String matter = createMatter(owner, createClient(owner, name(), "Priv"), "Private matter");
        MvcResult own = create(owner, event("HEARING", matter, null, 30));
        String id = read(own, "$.data.id");

        // not assigned: matter looks like it does not exist
        org.junit.jupiter.api.Assertions.assertEquals(404, create(other, event("HEARING", matter, null, 30))
                .getResponse().getStatus());
        mvc.perform(as(get("/api/v1/calendar/events/" + id), other)).andExpect(status().isNotFound());
        mvc.perform(as(get("/api/v1/calendar/events?matterId=" + matter), other)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    void attendeeWhoCannotSeeTheMatterIsRejected() throws Exception {
        String owner = token(user("LAWYER"));
        User outsider = user("LAWYER");
        String matter = createMatter(owner, createClient(owner, name(), "Leak"), "Leak matter");
        MvcResult r = create(owner, event("MEETING", matter, outsider.getId().toString(), 10));
        org.junit.jupiter.api.Assertions.assertEquals(400, r.getResponse().getStatus());
        org.junit.jupiter.api.Assertions.assertEquals("INVALID_ATTENDEE", read(r, "$.error.code"));
    }

    @Test
    void rescheduleAndCancelRequireReasonAndFreezeTheEvent() throws Exception {
        String t = token(user("LAWYER"));
        String matter = createMatter(t, createClient(t, name(), "Move"), "Move matter");
        String id = read(create(t, event("HEARING", matter, null, 24)), "$.data.id");

        mvc.perform(as(post("/api/v1/calendar/events/" + id + "/reschedule"), t).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'startsAt':'%s'}".formatted(when(72))))).andExpect(status().isBadRequest());
        mvc.perform(as(post("/api/v1/calendar/events/" + id + "/reschedule"), t).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'startsAt':'%s','reason':'Court adjourned'}".formatted(when(72)))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.rescheduleCount").value(1))
                .andExpect(jsonPath("$.data.statusReason").value("Court adjourned"));
        mvc.perform(as(post("/api/v1/calendar/events/" + id + "/cancel"), t).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'reason':'Settled'}"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED")).andExpect(jsonPath("$.data.canEdit").value(false));
        mvc.perform(as(post("/api/v1/calendar/events/" + id + "/complete"), t)).andExpect(status().isConflict());
    }

    @Test
    void receptionistSchedulesAppointmentButCannotTouchMatterEvents() throws Exception {
        User lawyer = user("LAWYER");
        String lt = token(lawyer);
        String matter = createMatter(lt, createClient(lt, name(), "Rec"), "Rec matter");
        String hearing = read(create(lt, event("HEARING", matter, null, 24)), "$.data.id");

        String rt = token(user("RECEPTIONIST"));
        MvcResult appt = create(rt, event("APPOINTMENT", null, lawyer.getId().toString(), 5));
        org.junit.jupiter.api.Assertions.assertEquals(201, appt.getResponse().getStatus());
        mvc.perform(as(get("/api/v1/calendar/events/" + hearing), rt)).andExpect(status().isNotFound());
        org.junit.jupiter.api.Assertions.assertEquals(404, create(rt, event("HEARING", matter, null, 24))
                .getResponse().getStatus());
        // the lawyer attends the appointment so sees it, but did not create it and cannot edit it
        String apptId = read(appt, "$.data.id");
        mvc.perform(as(get("/api/v1/calendar/events/" + apptId), lt)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.canEdit").value(false));
    }

    @Test
    void accountantHasNoCalendarAndRangeIsBounded() throws Exception {
        mvc.perform(as(get("/api/v1/calendar/events"), token(user("ACCOUNTANT")))).andExpect(status().isForbidden());
        String t = token(user("LAWYER"));
        mvc.perform(as(get("/api/v1/calendar/events?from=2026-01-01T00:00:00Z&to=2029-01-01T00:00:00Z"), t))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/calendar/events")).andExpect(status().isUnauthorized());
    }
}
