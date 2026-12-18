package rw.lexora.calendar;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.jayway.jsonpath.JsonPath;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import rw.lexora.identity.domain.User;
import rw.lexora.support.ApiTestBase;

/** A private calendar link: the person's own events and due tasks as .ics, open only to whoever holds the secret. */
class CalendarFeedIntegrationTest extends ApiTestBase {
    private String name() { return "Fd" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private String newToken(String access) throws Exception {
        return JsonPath.read(mvc.perform(as(post("/api/v1/calendar-feed"), access)).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.data.token");
    }

    private String feed(String token) throws Exception {
        return mvc.perform(get("/api/v1/calendar-feed/" + token + "/lexora.ics")).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/calendar")).andReturn().getResponse().getContentAsString();
    }

    private void event(User by, String title, String court) {
        jdbc.update("insert into calendar_events (event_type, title, court, starts_at, created_by) values ('HEARING', ?, ?, now() + interval '3 days', ?)", title, court, by.getId());
    }

    @Test
    void theLinkIsOpenWithoutSigningInAndListsOnlyThePersonsOwnEventsAndTasks() throws Exception {
        User me = user("LAWYER");
        User other = user("LAWYER");
        String access = token(me);
        String mine = "Mine" + name();
        String theirs = "Theirs" + name();
        event(me, mine, "High Court, Kigali; room 2");
        event(other, theirs, null);
        jdbc.update("insert into tasks (title, assignee_id, due_date, created_by) values (?, ?, current_date + 2, ?)", "File reply " + mine, me.getId(), me.getId());
        String ics = feed(newToken(access));
        Assertions.assertTrue(ics.startsWith("BEGIN:VCALENDAR\r\n"), ics);
        Assertions.assertTrue(ics.contains("SUMMARY:Hearing: " + mine), ics);
        Assertions.assertTrue(ics.contains("LOCATION:High Court\\, Kigali\\; room 2"), "commas and semicolons are escaped");
        Assertions.assertTrue(ics.contains("SUMMARY:Task due: File reply " + mine), ics);
        Assertions.assertTrue(ics.contains("DTSTART;VALUE=DATE:"), ics);
        Assertions.assertFalse(ics.contains(theirs), "someone else's event stays out");
        Assertions.assertTrue(ics.trim().endsWith("END:VCALENDAR"));
    }

    @Test
    void anUnknownShortOrReplacedSecretIsNotFoundAndSwitchingOffStopsTheFeed() throws Exception {
        String access = token(user("LAWYER"));
        mvc.perform(get("/api/v1/calendar-feed/abc/lexora.ics")).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/calendar-feed/" + "x".repeat(43) + "/lexora.ics")).andExpect(status().isNotFound());
        String first = newToken(access);
        feed(first);
        String second = newToken(access);
        mvc.perform(get("/api/v1/calendar-feed/" + first + "/lexora.ics")).andExpect(status().isNotFound());
        feed(second);
        mvc.perform(as(delete("/api/v1/calendar-feed"), access)).andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/calendar-feed/" + second + "/lexora.ics")).andExpect(status().isNotFound());
        mvc.perform(as(get("/api/v1/calendar-feed"), access)).andExpect(jsonPath("$.data.active").value(false));
    }

    @Test
    void statusShowsWhenTheLinkWasMadeAndUsedAndNeedsSignIn() throws Exception {
        String access = token(user("LAWYER"));
        mvc.perform(get("/api/v1/calendar-feed")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/calendar-feed")).andExpect(status().isUnauthorized());
        mvc.perform(as(get("/api/v1/calendar-feed"), access)).andExpect(jsonPath("$.data.active").value(false));
        String t = newToken(access);
        mvc.perform(as(get("/api/v1/calendar-feed"), access)).andExpect(jsonPath("$.data.active").value(true)).andExpect(jsonPath("$.data.lastUsedAt").doesNotExist());
        feed(t);
        mvc.perform(as(get("/api/v1/calendar-feed"), access)).andExpect(jsonPath("$.data.lastUsedAt").exists());
        Assertions.assertEquals(1, jdbc.queryForObject("select count(*) from calendar_feed_tokens where token_hash <> ?", Integer.class, t) >= 1 ? 1 : 0, "only a hash is stored");
        Assertions.assertEquals(0, jdbc.queryForObject("select count(*) from calendar_feed_tokens where token_hash = ?", Integer.class, t));
    }

    @Test
    void aPersonWhoIsNoLongerActiveHasNoFeed() throws Exception {
        User u = user("LAWYER");
        String t = newToken(token(u));
        feed(t);
        jdbc.update("update users set status = 'DISABLED' where id = ?", u.getId());
        mvc.perform(get("/api/v1/calendar-feed/" + t + "/lexora.ics")).andExpect(status().isNotFound());
    }
}
