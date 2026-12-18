package rw.lexora.portal;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import rw.lexora.identity.domain.User;
import rw.lexora.support.ApiTestBase;

/** Each side can see when the other has read what they sent. */
class MessageSeenIntegrationTest extends ApiTestBase {
    private String name() { return "Sn" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private MvcResult postJson(String token, String path, String body) throws Exception {
        return mvc.perform(as(post(path), token).contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn();
    }

    private String portalLogin(String staff, String clientId) throws Exception {
        MvcResult r = postJson(staff, "/api/v1/clients/" + clientId + "/portal-users", "{'email':'c-%s@client.rw','fullName':'Portal Person'}".formatted(UUID.randomUUID()));
        UUID uid = UUID.fromString(read(r, "$.data.userId"));
        jdbc.update("update users set status = 'ACTIVE', password_hash = ? where id = ?", encoder.encode(PW), uid);
        User u = users.findById(uid).orElseThrow();
        return token(u);
    }

    @Test
    void theClientReadingAStaffMessageShowsAsSeenToStaff() throws Exception {
        String lawyer = token(user("LAWYER"));
        String c = createClient(lawyer, name(), "Seen");
        String portal = portalLogin(lawyer, c);
        postJson(lawyer, "/api/v1/clients/" + c + "/messages", "{'body':'Please send the lease'}");
        mvc.perform(as(get("/api/v1/clients/" + c + "/messages"), lawyer)).andExpect(jsonPath("$.data[0].readAt").doesNotExist()).andExpect(jsonPath("$.data[0].read").value(false));
        mvc.perform(as(get("/api/v1/portal/messages"), portal)).andExpect(status().isOk()); // opening the thread is what marks it read
        mvc.perform(as(get("/api/v1/clients/" + c + "/messages"), lawyer)).andExpect(jsonPath("$.data[0].read").value(true)).andExpect(jsonPath("$.data[0].readAt").isNotEmpty());
    }

    @Test
    void staffReadingTheClientsMessageShowsAsSeenToTheClient() throws Exception {
        String lawyer = token(user("LAWYER"));
        String c = createClient(lawyer, name(), "Seen2");
        String portal = portalLogin(lawyer, c);
        postJson(portal, "/api/v1/portal/messages", "{'body':'When is my hearing?'}");
        mvc.perform(as(get("/api/v1/portal/messages"), portal)).andExpect(jsonPath("$.data[0].readAt").doesNotExist());
        mvc.perform(as(get("/api/v1/clients/" + c + "/messages"), lawyer)).andExpect(status().isOk()); // opening the thread is what marks it read
        mvc.perform(as(get("/api/v1/portal/messages"), portal)).andExpect(jsonPath("$.data[0].readAt").isNotEmpty());
    }
}
