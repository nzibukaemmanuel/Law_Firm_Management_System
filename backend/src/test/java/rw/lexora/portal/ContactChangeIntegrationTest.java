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

/** A client asks to change their contact details; nothing changes until staff accept. */
class ContactChangeIntegrationTest extends ApiTestBase {
    private String name() { return "Cc" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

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

    private String phoneOf(String clientId) {
        return jdbc.queryForObject("select phone from clients where id = ?::uuid", String.class, clientId);
    }

    @Test
    void changeWaitsForStaffThenAppliesAndIsAudited() throws Exception {
        String lawyer = token(user("LAWYER"));
        String c = createClient(lawyer, name(), "Contact");
        String portal = portalLogin(lawyer, c);
        String before = phoneOf(c);

        MvcResult sent = postJson(portal, "/api/v1/portal/contact", "{'phone':'+250788111222','email':'new@client.rw','address':'KG 7 Ave','city':'Kigali'}");
        assertThat(sent.getResponse().getStatus()).isEqualTo(201);
        String id = read(sent, "$.data.id");
        assertThat(phoneOf(c)).isEqualTo(before);                                         // not applied yet
        mvc.perform(as(get("/api/v1/portal/contact"), portal)).andExpect(jsonPath("$.data.pending.id").value(id));
        assertThat(postJson(portal, "/api/v1/portal/contact", "{'phone':'+250788333444'}").getResponse().getStatus()).isEqualTo(409);

        mvc.perform(as(get("/api/v1/portal-requests/contact-changes"), lawyer)).andExpect(jsonPath("$.data[?(@.id=='" + id + "')].changes[0]").isNotEmpty());
        assertThat(postJson(lawyer, "/api/v1/portal-requests/contact-changes/" + id + "/accept", "{}").getResponse().getStatus()).isEqualTo(200);
        assertThat(phoneOf(c)).isEqualTo("+250788111222");
        mvc.perform(as(get("/api/v1/portal/contact"), portal)).andExpect(jsonPath("$.data.current.city").value("Kigali"))
                .andExpect(jsonPath("$.data.pending").doesNotExist());
        assertThat(postJson(lawyer, "/api/v1/portal-requests/contact-changes/" + id + "/accept", "{}").getResponse().getStatus()).isEqualTo(409);

        String audited = jdbc.queryForObject("select string_agg(details::text, ' ') from audit_log where action like 'CONTACT_CHANGE_%' and entity_id = ?", String.class, c);
        assertThat(audited).contains("phone").doesNotContain("788111222").doesNotContain("new@client.rw");
    }

    @Test
    void rejectedWithdrawnUnchangedAndBadInputAreHandled() throws Exception {
        String lawyer = token(user("LAWYER"));
        String c = createClient(lawyer, name(), "Rej");
        String portal = portalLogin(lawyer, c);
        String before = phoneOf(c);

        assertThat(postJson(portal, "/api/v1/portal/contact", "{'phone':'abc'}").getResponse().getStatus()).isEqualTo(400);
        assertThat(postJson(portal, "/api/v1/portal/contact", "{'email':'not-an-email'}").getResponse().getStatus()).isEqualTo(400);
        // sending exactly what the firm has is not a change
        jdbc.update("update clients set phone = '+250788000111', city = 'Kigali' where id = ?::uuid", c);
        before = "+250788000111";
        assertThat(postJson(portal, "/api/v1/portal/contact", "{'phone':'+250788000111','city':'Kigali'}").getResponse().getStatus()).isEqualTo(400);

        String id = read(postJson(portal, "/api/v1/portal/contact", "{'phone':'+250788555666','city':'Huye'}"), "$.data.id");
        assertThat(postJson(lawyer, "/api/v1/portal-requests/contact-changes/" + id + "/reject", "{}").getResponse().getStatus()).isEqualTo(400);
        assertThat(postJson(lawyer, "/api/v1/portal-requests/contact-changes/" + id + "/reject", "{'reason':'Please send a proof of address'}").getResponse().getStatus()).isEqualTo(200);
        assertThat(phoneOf(c)).isEqualTo(before);

        mvc.perform(as(post("/api/v1/portal/contact/withdraw"), portal)).andExpect(status().isNotFound());   // nothing pending now
        postJson(portal, "/api/v1/portal/contact", "{'city':'Musanze'}");
        mvc.perform(as(post("/api/v1/portal/contact/withdraw"), portal)).andExpect(status().isNoContent());
        mvc.perform(as(get("/api/v1/portal-requests/contact-changes"), token(user("ACCOUNTANT")))).andExpect(status().isForbidden());
        mvc.perform(as(get("/api/v1/portal-requests/contact-changes"), portal)).andExpect(status().isForbidden());
    }
}
