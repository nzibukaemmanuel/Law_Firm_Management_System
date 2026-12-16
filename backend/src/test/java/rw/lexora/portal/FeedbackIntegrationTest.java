package rw.lexora.portal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import rw.lexora.identity.domain.User;
import rw.lexora.support.ApiTestBase;

class FeedbackIntegrationTest extends ApiTestBase {
    private String name() { return "Fb" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private MvcResult send(String token, String path, String body) throws Exception {
        return mvc.perform(as(post(path), token).contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn();
    }

    private String portalLogin(String staff, String clientId) throws Exception {
        MvcResult r = send(staff, "/api/v1/clients/" + clientId + "/portal-users", "{'email':'c-%s@client.rw','fullName':'Portal Person'}".formatted(UUID.randomUUID()));
        UUID uid = UUID.fromString(read(r, "$.data.userId"));
        jdbc.update("update users set status = 'ACTIVE', password_hash = ? where id = ?", encoder.encode(PW), uid);
        User u = users.findById(uid).orElseThrow();
        return token(u);
    }

    @Test
    void onlyClosedMattersAreAskedAboutAndEachIsAnsweredOnce() throws Exception {
        String lawyer = token(user("LAWYER"));
        String client = createClient(lawyer, name(), "Fb");
        String open = createMatter(lawyer, client, "Still open");
        String done = createMatter(lawyer, client, "Finished");
        String skipped = createMatter(lawyer, client, "Skipped one");
        jdbc.update("update matters set status = 'CLOSED' where id in (?::uuid, ?::uuid)", done, skipped);
        String portal = portalLogin(lawyer, client);

        mvc.perform(as(get("/api/v1/portal/feedback/pending"), portal)).andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[?(@.matterId=='" + open + "')]").isEmpty());
        // an open matter cannot be rated; rating must be 1-5
        assertThat(send(portal, "/api/v1/portal/matters/" + open + "/feedback", "{'rating':5}").getResponse().getStatus()).isEqualTo(404);
        assertThat(send(portal, "/api/v1/portal/matters/" + done + "/feedback", "{'rating':6}").getResponse().getStatus()).isEqualTo(400);
        assertThat(send(portal, "/api/v1/portal/matters/" + done + "/feedback", "{'rating':0}").getResponse().getStatus()).isEqualTo(400);
        assertThat(send(portal, "/api/v1/portal/matters/" + done + "/feedback", "{'rating':4,'comment':'Clear and quick'}").getResponse().getStatus()).isEqualTo(204);
        assertThat(send(portal, "/api/v1/portal/matters/" + done + "/feedback", "{'rating':5}").getResponse().getStatus()).isEqualTo(409);
        assertThat(send(portal, "/api/v1/portal/matters/" + skipped + "/feedback/skip", "{}").getResponse().getStatus()).isEqualTo(204);
        mvc.perform(as(get("/api/v1/portal/feedback/pending"), portal)).andExpect(jsonPath("$.data.length()").value(0));

        mvc.perform(as(get("/api/v1/portal-requests/feedback"), lawyer))
                .andExpect(jsonPath("$.data.recent[?(@.comment=='Clear and quick')].rating").value(org.hamcrest.Matchers.contains(4)))
                .andExpect(jsonPath("$.data.average").isNumber());
        assertThat(jdbc.queryForObject("select count(*) from audit_log where action = 'MATTER_FEEDBACK_GIVEN' and entity_id = ?", Integer.class, done)).isEqualTo(1);
    }

    @Test
    void anotherClientCannotAnswerAndPermissionsHold() throws Exception {
        String lawyer = token(user("LAWYER"));
        String client = createClient(lawyer, name(), "Own");
        String m = createMatter(lawyer, client, "Closed one");
        jdbc.update("update matters set status = 'CLOSED' where id = ?::uuid", m);
        String other = portalLogin(lawyer, createClient(lawyer, name(), "Oth"));
        assertThat(send(other, "/api/v1/portal/matters/" + m + "/feedback", "{'rating':1}").getResponse().getStatus()).isEqualTo(404);
        mvc.perform(as(get("/api/v1/portal/feedback/pending"), other)).andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(as(get("/api/v1/portal-requests/feedback"), other)).andExpect(status().isForbidden());
        mvc.perform(as(get("/api/v1/portal-requests/feedback"), token(user("ACCOUNTANT")))).andExpect(status().isForbidden());
        mvc.perform(as(get("/api/v1/portal/feedback/pending"), lawyer)).andExpect(status().isForbidden());
    }
}
