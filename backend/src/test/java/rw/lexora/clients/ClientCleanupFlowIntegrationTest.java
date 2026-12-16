package rw.lexora.clients;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.jayway.jsonpath.JsonPath;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import rw.lexora.support.ApiTestBase;

/**
 * The whole clean-up of a client that was set up and used by mistake, as a person would do it step by step:
 * message, portal login, archive, then permanent deletion, with the system saying what is in the way each time.
 */
class ClientCleanupFlowIntegrationTest extends ApiTestBase {
    private MvcResult send(String token, String path, String body) throws Exception {
        return mvc.perform(as(post(path), token).contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn();
    }

    private String blockers(String token, String client) throws Exception {
        MvcResult r = send(token, "/api/v1/clients/" + client + "/delete", "{'reason':'Cleanup'}");
        assertThat(r.getResponse().getStatus()).isEqualTo(409);
        return JsonPath.read(r.getResponse().getContentAsString(), "$.error.message");
    }

    @Test
    void aMistakenClientWithAMessageAndALoginCanBeFullyCleanedUp() throws Exception {
        String lawyer = token(user("LAWYER"));
        String partner = token(user("MANAGING_PARTNER"));
        String admin = token(user("ADMINISTRATOR"));
        String client = createClient(lawyer, "Flow" + UUID.randomUUID().toString().replace("-", "").substring(0, 10), "Flow");

        // the firm invites the client and writes to them; the client signs in and answers
        String email = "flow-" + UUID.randomUUID().toString().substring(0, 8) + "@client.rw";
        String login = JsonPath.read(send(lawyer, "/api/v1/clients/" + client + "/portal-users",
                "{'email':'%s','fullName':'Flow Person'}".formatted(email)).getResponse().getContentAsString(), "$.data.userId");
        jdbc.update("update users set status = 'ACTIVE' where id = ?::uuid", login);
        assertThat(send(lawyer, "/api/v1/clients/" + client + "/messages", "{'body':'Here is the link to join'}").getResponse().getStatus()).isEqualTo(201);
        jdbc.update("insert into messages (client_id, sender_user_id, sender_kind, body) values (?::uuid, ?::uuid, 'CLIENT', 'Thanks')", client, login);

        // 1. an active client cannot be deleted
        assertThat(send(partner, "/api/v1/clients/" + client + "/delete", "{'reason':'Cleanup'}").getResponse().getStatus()).isEqualTo(409);
        mvc.perform(as(post("/api/v1/clients/" + client + "/archive"), partner)).andExpect(status().isOk());

        // 2. archived, but it still has two messages and a login
        assertThat(blockers(partner, client)).contains("2 messages").contains("1 portal login");

        // 3. the login is revoked (a portal manager does that), then erased: an administrator asks, the partner approves
        mvc.perform(as(delete("/api/v1/clients/" + client + "/portal-users/" + login), lawyer)).andExpect(status().isOk());
        MvcResult erase = send(admin, "/api/v1/clients/" + client + "/portal-users/" + login + "/erase", "{'reason':'Not needed'}");
        assertThat(erase.getResponse().getStatus()).isEqualTo(202);
        String eraseApproval = JsonPath.read(erase.getResponse().getContentAsString(), "$.data.approval.id");
        assertThat(send(partner, "/api/v1/approvals/" + eraseApproval + "/approve", "{}").getResponse().getStatus()).isEqualTo(200);
        assertThat(blockers(partner, client)).contains("2 messages").doesNotContain("portal login");

        // 4. the messages are deleted one by one, each with a reason
        for (String id : jdbc.queryForList("select id::text from messages where client_id = ?::uuid", String.class, client)) {
            assertThat(send(partner, "/api/v1/clients/" + client + "/messages/" + id + "/delete", "{'reason':'Sent in error'}").getResponse().getStatus()).isEqualTo(200);
        }

        // 5. now the deletion can be asked for, and is carried out only after someone else approves it
        MvcResult asked = send(partner, "/api/v1/clients/" + client + "/delete", "{'reason':'Created by mistake'}");
        assertThat(asked.getResponse().getStatus()).isEqualTo(202);
        String approval = JsonPath.read(asked.getResponse().getContentAsString(), "$.data.approval.id");
        assertThat(send(partner, "/api/v1/approvals/" + approval + "/approve", "{}").getResponse().getStatus()).isEqualTo(403);
        assertThat(send(admin, "/api/v1/approvals/" + approval + "/approve", "{}").getResponse().getStatus()).isEqualTo(200);
        mvc.perform(as(get("/api/v1/clients/" + client), partner)).andExpect(status().isNotFound());

        // the audit trail keeps the whole story, with no names, emails or message text
        String trail = String.join(" ", jdbc.queryForList("select action || ' ' || coalesce(details::text,'') from audit_log where entity_id = ?", String.class, client));
        assertThat(trail).contains("PORTAL_LOGIN_ERASED").contains("CLIENT_MESSAGE_DELETED").contains("CLIENT_DELETED")
                .doesNotContain(email).doesNotContain("Flow Person").doesNotContain("Here is the link").doesNotContain("Thanks");
        // the login's address is free again
        assertThat(jdbc.queryForObject("select count(*) from users where lower(email) = lower(?)", Long.class, email)).isZero();
    }
}
