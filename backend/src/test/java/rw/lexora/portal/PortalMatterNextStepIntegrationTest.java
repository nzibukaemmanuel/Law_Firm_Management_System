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

    private MvcResult put(String token, String path, String body) throws Exception {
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
        MvcResult r = put(lawyer, "/api/v1/matters/" + m + "/client-updates/next-step", "{'text':'We are preparing your reply to the court','on':'2027-01-20'}");
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        mvc.perform(as(get("/api/v1/portal/matters"), portal)).andExpect(jsonPath("$.data[0].nextStep").value("We are preparing your reply to the court"))
                .andExpect(jsonPath("$.data[0].nextStepOn").value("2027-01-20"));
        mvc.perform(as(get("/api/v1/matters/" + m + "/client-updates/next-step"), lawyer)).andExpect(jsonPath("$.data.text").value("We are preparing your reply to the court"));
        put(lawyer, "/api/v1/matters/" + m + "/client-updates/next-step", "{'text':''}");
        mvc.perform(as(get("/api/v1/portal/matters"), portal)).andExpect(jsonPath("$.data[0].nextStep").doesNotExist());
    }

    @Test
    void aDateAloneIsRefused() throws Exception {
        String lawyer = token(user("LAWYER"));
        String m = createMatter(lawyer, createClient(lawyer, name(), "Date"), "Date matter");
        MvcResult r = put(lawyer, "/api/v1/matters/" + m + "/client-updates/next-step", "{'on':'2027-01-20'}");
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
        put(lawyer, "/api/v1/matters/" + m + "/client-updates/next-step", body);
        put(lawyer, "/api/v1/matters/" + m + "/client-updates/next-step", body);
        Long n = jdbc.queryForObject("select count(*) from notifications n join client_users cu on cu.user_id = n.user_id where cu.client_id = ?::uuid and n.title like 'The next step%'", Long.class, c);
        assertThat(n).isEqualTo(1);
    }

    @Test
    void anotherMattersStaffCannotSetIt() throws Exception {
        String lawyer = token(user("LAWYER"));
        String other = token(user("LAWYER"));
        String m = createMatter(lawyer, createClient(lawyer, name(), "Mine"), "Not theirs");
        assertThat(put(other, "/api/v1/matters/" + m + "/client-updates/next-step", "{'text':'x'}").getResponse().getStatus()).isEqualTo(404);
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
}
