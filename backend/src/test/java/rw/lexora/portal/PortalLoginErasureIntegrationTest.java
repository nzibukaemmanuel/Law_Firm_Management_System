package rw.lexora.portal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.jayway.jsonpath.JsonPath;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import rw.lexora.support.ApiTestBase;

/** A login that appears in records is erased (anonymised) with a reason and a second person's approval. */
class PortalLoginErasureIntegrationTest extends ApiTestBase {
    private MvcResult erase(String token, String client, String user, String body) throws Exception {
        return mvc.perform(as(post("/api/v1/clients/" + client + "/portal-users/" + user + "/erase"), token)
                .contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn();
    }

    @Test
    void anUsedLoginIsAnonymisedAfterApprovalAndItsEmailIsFreeAgain() throws Exception {
        String lawyer = token(user("LAWYER"));
        String partner = token(user("MANAGING_PARTNER"));
        String admin = token(user("ADMINISTRATOR"));
        String client = createClient(lawyer, "Er" + UUID.randomUUID().toString().replace("-", "").substring(0, 10), "Erase");
        String email = "erase-" + UUID.randomUUID().toString().substring(0, 8) + "@client.rw";
        MvcResult invited = mvc.perform(as(post("/api/v1/clients/" + client + "/portal-users"), lawyer).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'email':'%s','fullName':'Portal Person'}".formatted(email)))).andReturn();
        String id = JsonPath.read(invited.getResponse().getContentAsString(), "$.data.userId");
        jdbc.update("update users set status = 'ACTIVE' where id = ?::uuid", id);
        jdbc.update("insert into messages (client_id, sender_user_id, sender_kind, body) values (?::uuid, ?::uuid, 'CLIENT', 'hello')", client, id);

        // removal is refused because the login appears in a record
        mvc.perform(as(delete("/api/v1/clients/" + client + "/portal-users/" + id + "?permanent=true"), lawyer)).andExpect(status().isConflict());

        assertThat(erase(lawyer, client, id, "{'reason':'Not needed'}").getResponse().getStatus()).isEqualTo(403);   // no permission
        assertThat(erase(partner, client, id, "{'reason':'Not needed'}").getResponse().getStatus()).isEqualTo(409);  // still in use
        mvc.perform(as(delete("/api/v1/clients/" + client + "/portal-users/" + id), lawyer)).andExpect(status().isOk()); // revoke
        assertThat(erase(partner, client, id, "{'reason':' '}").getResponse().getStatus()).isEqualTo(400);

        MvcResult asked = erase(partner, client, id, "{'reason':'Not needed'}");
        assertThat(asked.getResponse().getStatus()).isEqualTo(202);
        String approval = JsonPath.read(asked.getResponse().getContentAsString(), "$.data.approval.id");
        assertThat(jdbc.queryForObject("select count(*) from users where lower(email) = lower(?)", Long.class, email)).isEqualTo(1L); // not yet

        mvc.perform(as(post("/api/v1/approvals/" + approval + "/approve"), partner).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        mvc.perform(as(post("/api/v1/approvals/" + approval + "/approve"), admin).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk());

        assertThat(jdbc.queryForObject("select count(*) from users where lower(email) = lower(?)", Long.class, email)).isZero();
        assertThat(jdbc.queryForObject("select full_name from users where id = ?::uuid", String.class, id)).isEqualTo("Erased user");
        assertThat(jdbc.queryForObject("select status from users where id = ?::uuid", String.class, id)).isEqualTo("DISABLED");
        assertThat(jdbc.queryForObject("select count(*) from client_users where client_id = ?::uuid", Long.class, client)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from messages where client_id = ?::uuid", Long.class, client)).isEqualTo(1L); // history kept
        String details = jdbc.queryForObject("select details::text from audit_log where action = 'PORTAL_LOGIN_ERASED' and entity_id = ?", String.class, client);
        assertThat(details).contains("Not needed").contains(id).doesNotContain(email).doesNotContain("Portal Person");

        // the address can be invited again
        assertThat(mvc.perform(as(post("/api/v1/clients/" + client + "/portal-users"), lawyer).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'email':'%s','fullName':'New Person'}".formatted(email)))).andReturn().getResponse().getStatus()).isEqualTo(201);
    }
}
