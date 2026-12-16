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

/** A lawyer writes progress updates for the client; the client sees them and plain status events, never internal notes. */
class ClientProgressIntegrationTest extends ApiTestBase {
    private String name() { return "Pr" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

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

    @Test
    void clientSeesPublishedUpdatesAndStatusEventsButNotInternalNotesOrReasons() throws Exception {
        String lawyer = token(user("LAWYER"));
        String c = createClient(lawyer, name(), "Prog");
        String m = createMatter(lawyer, c, "Progress matter");
        String portal = portalLogin(lawyer, c);

        postJson(lawyer, "/api/v1/matters/" + m + "/events", "{'type':'NOTE','title':'Weak witness, settle','privileged':false}");
        postJson(lawyer, "/api/v1/matters/" + m + "/status", "{'status':'ACTIVE','reason':'Client owes us money'}");
        mvc.perform(as(post("/api/v1/matters/" + m + "/client-updates").contentType(MediaType.APPLICATION_JSON)
                .content(json("{'title':'Court date set','body':'The hearing will be in January.'}")), lawyer))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.title").value("Court date set"));

        MvcResult r = mvc.perform(as(get("/api/v1/portal/matters/" + m + "/progress"), portal)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.kind=='UPDATE')].title").value("Court date set"))
                .andExpect(jsonPath("$.data[?(@.kind=='OPENED')]").exists())
                .andExpect(jsonPath("$.data[?(@.kind=='STATUS')].title").value("Your matter is now: Active")).andReturn();
        String body = r.getResponse().getContentAsString();
        assertThat(body).doesNotContain("Weak witness").doesNotContain("owes us money");
    }

    @Test
    void retractedUpdatesDisappearForTheClientButStayInTheStaffHistory() throws Exception {
        String lawyer = token(user("LAWYER"));
        String c = createClient(lawyer, name(), "Ret");
        String m = createMatter(lawyer, c, "Retract matter");
        String portal = portalLogin(lawyer, c);
        String id = read(postJson(lawyer, "/api/v1/matters/" + m + "/client-updates", "{'title':'Oops wrong thing'}"), "$.data.id");

        mvc.perform(as(post("/api/v1/matters/" + m + "/client-updates/" + id + "/retract"), lawyer)).andExpect(status().isNoContent());
        mvc.perform(as(get("/api/v1/portal/matters/" + m + "/progress"), portal))
                .andExpect(jsonPath("$.data[?(@.kind=='UPDATE')]").isEmpty());
        mvc.perform(as(get("/api/v1/matters/" + m + "/client-updates"), lawyer)).andExpect(jsonPath("$.data[0].retracted").value(true));
        mvc.perform(as(post("/api/v1/matters/" + m + "/client-updates/" + id + "/retract"), lawyer)).andExpect(status().isNotFound());

        // the audit log says it happened but never what it said
        String details = jdbc.queryForObject("select string_agg(coalesce(details::text,''), ' ') from audit_log where action like 'CLIENT_UPDATE_%' and entity_id = ?",
                String.class, m);
        assertThat(details).doesNotContain("Oops");
    }

    @Test
    void aClientCannotSeeAnotherClientsMatterAndOnlyAssignedStaffCanWrite() throws Exception {
        String lawyer = token(user("LAWYER"));
        String c1 = createClient(lawyer, name(), "A");
        String c2 = createClient(lawyer, name(), "B");
        String m2 = createMatter(lawyer, c2, "Not yours");
        String portal1 = portalLogin(lawyer, c1);
        mvc.perform(as(get("/api/v1/portal/matters/" + m2 + "/progress"), portal1)).andExpect(status().isNotFound());

        String otherLawyer = token(user("LAWYER"));
        mvc.perform(as(post("/api/v1/matters/" + m2 + "/client-updates").contentType(MediaType.APPLICATION_JSON)
                .content(json("{'title':'x'}")), otherLawyer)).andExpect(status().is4xxClientError());
        mvc.perform(as(post("/api/v1/matters/" + m2 + "/client-updates").contentType(MediaType.APPLICATION_JSON)
                .content(json("{'title':'x'}")), portal1)).andExpect(status().isForbidden());
    }
}
