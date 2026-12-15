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

/** A portal login nobody has used can be removed (freeing its email); a used one is kept and revoked instead. */
class PortalAccountRemovalIntegrationTest extends ApiTestBase {
    private String name() { return "Rm" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private MvcResult invite(String staff, String clientId, String email) throws Exception {
        return mvc.perform(as(post("/api/v1/clients/" + clientId + "/portal-users"), staff).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'email':'%s','fullName':'Portal Person'}".formatted(email)))).andReturn();
    }

    private String userId(MvcResult r) throws Exception { return JsonPath.read(r.getResponse().getContentAsString(), "$.data.userId"); }

    private long count(String email) {
        return jdbc.queryForObject("select count(*) from users where lower(email) = lower(?)", Long.class, email);
    }

    @Test
    void anUnusedLoginCanBeRemovedAndItsEmailInvitedAgain() throws Exception {
        String lawyer = token(user("LAWYER"));
        String client = createClient(lawyer, name(), "Rm");
        String email = "rm-" + UUID.randomUUID().toString().substring(0, 8) + "@client.rw";
        String id = userId(invite(lawyer, client, email));
        assertThat(count(email)).isEqualTo(1);

        mvc.perform(as(delete("/api/v1/clients/" + client + "/portal-users/" + id + "?permanent=true"), lawyer)).andExpect(status().isOk());
        assertThat(count(email)).isZero();
        mvc.perform(as(get("/api/v1/clients/" + client + "/portal-users"), lawyer)).andExpect(jsonPath("$.data.length()").value(0));
        assertThat(jdbc.queryForObject("select count(*) from audit_log where action = 'PORTAL_ACCESS_REMOVED' and entity_id = ?",
                Long.class, client)).isEqualTo(1L);

        // the address is free again
        org.junit.jupiter.api.Assertions.assertEquals(201, invite(lawyer, client, email).getResponse().getStatus());
    }

    @Test
    void aLoginThatHasBeenUsedIsKeptAndOnlyRevoked() throws Exception {
        String lawyer = token(user("LAWYER"));
        String client = createClient(lawyer, name(), "Used");
        String email = "used-" + UUID.randomUUID().toString().substring(0, 8) + "@client.rw";
        String id = userId(invite(lawyer, client, email));
        jdbc.update("update users set status = 'ACTIVE' where id = ?::uuid", id);

        mvc.perform(as(delete("/api/v1/clients/" + client + "/portal-users/" + id + "?permanent=true"), lawyer))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.error.code").value("PORTAL_USER_ACTIVE"));
        assertThat(count(email)).isEqualTo(1);
        // revoking still works as before
        mvc.perform(as(delete("/api/v1/clients/" + client + "/portal-users/" + id), lawyer)).andExpect(status().isOk());
        assertThat(count(email)).isEqualTo(1);
    }

    @Test
    void removalChecksTheClientAndThePermission() throws Exception {
        String lawyer = token(user("LAWYER"));
        String client = createClient(lawyer, name(), "A");
        String other = createClient(lawyer, name(), "B");
        String id = userId(invite(lawyer, client, "rm2-" + UUID.randomUUID().toString().substring(0, 8) + "@client.rw"));

        mvc.perform(as(delete("/api/v1/clients/" + other + "/portal-users/" + id + "?permanent=true"), lawyer)).andExpect(status().isNotFound());
        mvc.perform(as(delete("/api/v1/clients/" + client + "/portal-users/" + id + "?permanent=true"), token(user("RECEPTIONIST"))))
                .andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("select count(*) from users where id = ?::uuid", Long.class, id)).isEqualTo(1L);
    }

    @Test
    void aTakenEmailSaysWhoHoldsIt() throws Exception {
        String lawyer = token(user("LAWYER"));
        String first = createClient(lawyer, name(), "First");
        String second = createClient(lawyer, name(), "Second");
        String firstRef = jdbc.queryForObject("select reference from clients where id = ?::uuid", String.class, first);
        String email = "held-" + UUID.randomUUID().toString().substring(0, 8) + "@client.rw";
        org.junit.jupiter.api.Assertions.assertEquals(201, invite(lawyer, first, email).getResponse().getStatus());

        MvcResult again = invite(lawyer, first, email.toUpperCase());
        assertThat(again.getResponse().getStatus()).isEqualTo(409);
        assertThat(again.getResponse().getContentAsString()).contains("already has portal access for this client");

        MvcResult elsewhere = invite(lawyer, second, email);
        assertThat(elsewhere.getResponse().getStatus()).isEqualTo(409);
        assertThat(elsewhere.getResponse().getContentAsString()).contains("another client").contains(firstRef);

        MvcResult staff = invite(lawyer, second, user("LAWYER").getEmail());
        assertThat(staff.getResponse().getStatus()).isEqualTo(409);
        assertThat(staff.getResponse().getContentAsString()).contains("staff account");
    }
}
