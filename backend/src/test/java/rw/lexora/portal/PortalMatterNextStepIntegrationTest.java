package rw.lexora.portal;

import static org.assertj.core.api.Assertions.assertThat;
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

/** The client sees the next step the firm wrote and the next hearing, and can put a hearing in their own calendar. */
class PortalMatterNextStepIntegrationTest extends ApiTestBase {
    private String name() { return "Ns" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private MvcResult postJson(String token, String path, String body) throws Exception {
        return mvc.perform(as(post(path), token).contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn();
    }

    private String portalLogin(String staff, String clientId) throws Exception {
        MvcResult r = postJson(staff, "/api/v1/clients/" + clientId + "/portal-users",
                "{'email':'c-%s@client.rw','fullName':'Portal Person'}".formatted(UUID.randomUUID()));
        UUID uid = UUID.fromString(read(r, "$.data.userId"));
        jdbc.update("update users set status = 'ACTIVE', password_hash = ? where id = ?", encoder.encode(PW), uid);
        User u = users.findById(uid).orElseThrow();
        return token(u);
    }

    private MvcResult putJson(String token, String path, String body) throws Exception {
        return mvc.perform(as(put(path), token).contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn();
    }

    private String hearing(String lawyer, String matter, int days, String title, String court) throws Exception {
        return read(postJson(lawyer, "/api/v1/calendar/events", "{'eventType':'HEARING','title':'%s','matterId':'%s','startsAt':'%s','court':'%s'}"
                .formatted(title, matter, Instant.now().plus(days, ChronoUnit.DAYS), court)), "$.data.id");
    }
    @Test
    void theNextStepStaffWriteReachesTheClientAndCanBeCleared() throws Exception {
        String lawyer = token(user("LAWYER"));
        String c = createClient(lawyer, name(), "Step");
        String m = createMatter(lawyer, c, "Step matter");
        String portal = portalLogin(lawyer, c);
        MvcResult r = putJson(lawyer, "/api/v1/matters/" + m + "/client-updates/next-step", "{'text':'We are preparing your reply to the court','on':'2027-01-20'}");
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        mvc.perform(as(get("/api/v1/portal/matters"), portal)).andExpect(jsonPath("$.data[0].nextStep").value("We are preparing your reply to the court"))
                .andExpect(jsonPath("$.data[0].nextStepOn").value("2027-01-20"));
        mvc.perform(as(get("/api/v1/matters/" + m + "/client-updates/next-step"), lawyer)).andExpect(jsonPath("$.data.text").value("We are preparing your reply to the court"));
        putJson(lawyer, "/api/v1/matters/" + m + "/client-updates/next-step", "{'text':''}");
        mvc.perform(as(get("/api/v1/portal/matters"), portal)).andExpect(jsonPath("$.data[0].nextStep").doesNotExist());
    }

    @Test
    void aDateAloneIsRefused() throws Exception {
        String lawyer = token(user("LAWYER"));
        String m = createMatter(lawyer, createClient(lawyer, name(), "Date"), "Date matter");
        MvcResult r = putJson(lawyer, "/api/v1/matters/" + m + "/client-updates/next-step", "{'on':'2027-01-20'}");
        assertThat(r.getResponse().getStatus()).isEqualTo(400);
        assertThat(r.getResponse().getContentAsString()).contains("NEXT_STEP_REQUIRED");
    }
    @Test
    void theClientIsToldOnlyWhenTheNextStepChanges() throws Exception {
        String lawyer = token(user("LAWYER"));
        String c = createClient(lawyer, name(), "Told");
        String m = createMatter(lawyer, c, "Told matter");
        portalLogin(lawyer, c);
        String body = "{'text':'Waiting for the court to set a date'}";
        putJson(lawyer, "/api/v1/matters/" + m + "/client-updates/next-step", body);
        putJson(lawyer, "/api/v1/matters/" + m + "/client-updates/next-step", body);
        Long n = jdbc.queryForObject("select count(*) from notifications n join client_users cu on cu.user_id = n.user_id where cu.client_id = ?::uuid and n.title like 'The next step%'", Long.class, c);
        assertThat(n).isEqualTo(1);
    }

    @Test
    void anotherMattersStaffCannotSetIt() throws Exception {
        String lawyer = token(user("LAWYER"));
        String other = token(user("LAWYER"));
        String m = createMatter(lawyer, createClient(lawyer, name(), "Mine"), "Not theirs");
        assertThat(putJson(other, "/api/v1/matters/" + m + "/client-updates/next-step", "{'text':'x'}").getResponse().getStatus()).isEqualTo(404);
    }
    @Test
    void theNextHearingShowsDateAndCourtButNotTheInternalTitle() throws Exception {
        String lawyer = token(user("LAWYER"));
        String c = createClient(lawyer, name(), "Hear");
        String m = createMatter(lawyer, c, "Hearing matter");
        String portal = portalLogin(lawyer, c);
        hearing(lawyer, m, 20, "Settle if they offer 50 percent", "Commercial Court");
        hearing(lawyer, m, 6, "Secret strategy session", "High Court");
        MvcResult list = mvc.perform(as(get("/api/v1/portal/matters"), portal)).andExpect(jsonPath("$.data[0].nextHearing.court").value("High Court")).andReturn();
        MvcResult progress = mvc.perform(as(get("/api/v1/portal/matters/" + m + "/progress"), portal)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.kind=='HEARING')]", org.hamcrest.Matchers.hasSize(2))).andReturn();
        assertThat(progress.getResponse().getContentAsString()).contains("Court hearing at High Court").doesNotContain("Secret").doesNotContain("Settle if");
        assertThat(list.getResponse().getContentAsString()).doesNotContain("Secret");
    }
    @Test
    void theClientCanDownloadTheirHearingAsACalendarFile() throws Exception {
        String lawyer = token(user("LAWYER"));
        String c = createClient(lawyer, name(), "Ics");
        String m = createMatter(lawyer, c, "Ics matter");
        String portal = portalLogin(lawyer, c);
        String e = hearing(lawyer, m, 8, "Private note about the judge", "Court of Appeal, Kigali");
        MvcResult r = mvc.perform(as(get("/api/v1/portal/events/" + e + "/calendar.ics"), portal)).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/calendar")).andReturn();
        String ics = r.getResponse().getContentAsString();
        assertThat(ics).startsWith("BEGIN:VCALENDAR").contains("SUMMARY:Court hearing").contains("LOCATION:Court of Appeal\\, Kigali").contains("UID:" + e + "@lexora");
        assertThat(ics).doesNotContain("judge").doesNotContain("Private");
        assertThat(ics).contains("\r\nEND:VEVENT\r\n");
    }

    @Test
    void anotherClientOrACancelledHearingGetsNoCalendarFile() throws Exception {
        String lawyer = token(user("LAWYER"));
        String c1 = createClient(lawyer, name(), "One");
        String c2 = createClient(lawyer, name(), "Two");
        String m1 = createMatter(lawyer, c1, "One matter");
        String portal1 = portalLogin(lawyer, c1);
        String portal2 = portalLogin(lawyer, c2);
        String e = hearing(lawyer, m1, 5, "Hearing", "High Court");
        mvc.perform(as(get("/api/v1/portal/events/" + e + "/calendar.ics"), portal2)).andExpect(status().isNotFound());
        postJson(lawyer, "/api/v1/calendar/events/" + e + "/cancel", "{'reason':'Postponed'}");
        mvc.perform(as(get("/api/v1/portal/events/" + e + "/calendar.ics"), portal1)).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/portal/events/" + e + "/calendar.ics")).andExpect(status().isUnauthorized());
    }

    @Test
    void textIsEscapedForTheCalendarFormat() {
        assertThat(PortalCalendarService.escape("A, B; C\\D\nE")).isEqualTo("A\\, B\\; C\\\\D\\nE");
    }
}
