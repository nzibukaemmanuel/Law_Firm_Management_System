package rw.lexora.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import rw.lexora.identity.auth.CapturingMessageSender;
import rw.lexora.identity.domain.User;
import rw.lexora.support.ApiTestBase;

/** The morning summary: counts only, weekdays after 07:30 Kigali, once a day, and only when there is something to say. */
class StaffDigestIntegrationTest extends ApiTestBase {
    @Autowired StaffDigestService digest;
    @Autowired CapturingMessageSender mail;

    @AfterEach
    void reset() { digest.useClock(Clock.system(StaffDigestService.KIGALI)); }

    private void at(String isoUtc) { digest.useClock(Clock.fixed(Instant.parse(isoUtc), StaffDigestService.KIGALI)); }

    private void task(User u, String due) {
        jdbc.update("insert into tasks (title, assignee_id, due_date, created_by) values ('t', ?, date '" + due + "', ?)", u.getId(), u.getId());
    }

    private long summaries(String email) { return mail.to(email).stream().filter(m -> m.subject().equals("LEXORA: your day")).count(); }

    @Test
    void sendsOneCountsOnlySummaryOnAWeekdayMorning() throws Exception {
        User u = user("LAWYER");
        task(u, "2027-03-03");
        task(u, "2027-03-03");
        task(u, "2027-02-20");
        at("2027-03-03T04:00:00Z"); // 06:00 in Kigali: too early
        digest.runOnce();
        assertThat(summaries(u.getEmail())).isZero();

        at("2027-03-03T08:00:00Z"); // 10:00
        digest.runOnce();
        assertThat(summaries(u.getEmail())).isEqualTo(1);
        String body = mail.to(u.getEmail()).get(mail.to(u.getEmail()).size() - 1).body();
        assertThat(body).contains("2 tasks due today").contains("1 overdue task").doesNotContain("t'");
        digest.runOnce();
        assertThat(summaries(u.getEmail())).isEqualTo(1); // never twice in a day
    }

    @Test
    void nothingAtTheWeekendOrWhenThereIsNothingToSayOrWhenSwitchedOff() throws Exception {
        User busy = user("LAWYER");
        task(busy, "2027-03-06");
        at("2027-03-06T08:00:00Z"); // Saturday
        digest.runOnce();
        assertThat(summaries(busy.getEmail())).isZero();

        User off = user("LAWYER");
        task(off, "2027-03-08");
        mvc.perform(as(put("/api/v1/account/digest"), token(off)).contentType(MediaType.APPLICATION_JSON).content(json("{'email':false,'sms':false}"))).andExpect(status().isOk());
        User quiet = user("LAWYER");
        at("2027-03-08T08:00:00Z"); // Monday
        digest.runOnce();
        assertThat(summaries(off.getEmail())).isZero();
        assertThat(summaries(quiet.getEmail())).isZero();
        assertThat(summaries(busy.getEmail())).isEqualTo(1); // its Saturday task is now overdue, so Monday has something to say
    }

    @Test
    void aStaffMemberCannotSwitchOnTextsWithoutAPhone() throws Exception {
        User u = user("LAWYER");
        mvc.perform(as(get("/api/v1/account/digest"), token(u))).andExpect(status().isOk()).andExpect(jsonPath("$.data.email").value(true)).andExpect(jsonPath("$.data.hasPhone").value(false));
        mvc.perform(as(put("/api/v1/account/digest"), token(u)).contentType(MediaType.APPLICATION_JSON).content(json("{'email':true,'sms':true}"))).andExpect(status().isBadRequest());
    }
}
