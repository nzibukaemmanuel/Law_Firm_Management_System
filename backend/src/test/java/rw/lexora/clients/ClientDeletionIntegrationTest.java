package rw.lexora.clients;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import rw.lexora.support.ApiTestBase;

/** An archived client with no records can be deleted for good, but only with a reason and a second person's approval. */
class ClientDeletionIntegrationTest extends ApiTestBase {
    private String name() { return "Del" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private MvcResult deleteRequest(String token, String client) throws Exception {
        return mvc.perform(as(post("/api/v1/clients/" + client + "/delete"), token).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'reason':'Created by mistake'}"))).andReturn();
    }

    private void archive(String token, String client) throws Exception {
        mvc.perform(as(post("/api/v1/clients/" + client + "/archive"), token)).andExpect(status().isOk());
    }

    @Test
    void anArchivedEmptyClientIsDeletedOnlyAfterAnotherPersonApproves() throws Exception {
        String lawyer = token(user("LAWYER"));
        String partner = token(user("MANAGING_PARTNER"));
        String admin = token(user("ADMINISTRATOR"));
        String clientName = name();
        String client = createClient(lawyer, clientName, "Gone");
        archive(partner, client);

        MvcResult asked = deleteRequest(partner, client);
        assertThat(asked.getResponse().getStatus()).isEqualTo(202);
        Boolean deleted = read(asked, "$.data.deleted");
        assertThat(deleted).isFalse();
        String approval = read(asked, "$.data.approval.id");
        mvc.perform(as(get("/api/v1/clients/" + client), partner)).andExpect(status().isOk()); // still there

        // not by the person who asked, then by someone else
        mvc.perform(as(post("/api/v1/approvals/" + approval + "/approve"), partner).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        mvc.perform(as(post("/api/v1/approvals/" + approval + "/approve"), admin).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk());

        mvc.perform(as(get("/api/v1/clients/" + client), partner)).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("select count(*) from clients where id = ?::uuid", Long.class, client)).isZero();
        String details = jdbc.queryForObject("select details::text from audit_log where action = 'CLIENT_DELETED' and entity_id = ?",
                String.class, client);
        assertThat(details).contains("CL-").contains("Created by mistake").doesNotContain(clientName); // the name is not kept
    }

    @Test
    void aClientMustBeArchivedAndEmptyAndTheCallerMustBeAllowed() throws Exception {
        String lawyer = token(user("LAWYER"));
        String partner = token(user("MANAGING_PARTNER"));

        String active = createClient(lawyer, name(), "Active");
        MvcResult notArchived = deleteRequest(partner, active);
        assertThat(notArchived.getResponse().getStatus()).isEqualTo(409);
        String code1 = read(notArchived, "$.error.code");
        assertThat(code1).isEqualTo("NOT_ARCHIVED");

        // a lawyer may not delete, even an archived client
        String other = createClient(lawyer, name(), "Other");
        archive(partner, other);
        assertThat(deleteRequest(lawyer, other).getResponse().getStatus()).isEqualTo(403);

        // a client with any record stays: here a logged communication
        String kept = createClient(lawyer, name(), "Kept");
        mvc.perform(as(post("/api/v1/clients/" + kept + "/communications"), lawyer).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'channel':'call','direction':'inbound','summary':'Client called about a new matter'}"))).andExpect(status().isCreated());
        archive(partner, kept);
        MvcResult blocked = deleteRequest(partner, kept);
        assertThat(blocked.getResponse().getStatus()).isEqualTo(409);
        String code2 = read(blocked, "$.error.code");
        assertThat(code2).isEqualTo("CLIENT_HAS_RECORDS");
        assertThat(blocked.getResponse().getContentAsString()).contains("1 communication log entry");
        mvc.perform(as(get("/api/v1/clients/" + kept), partner)).andExpect(status().isOk());

        // a reason is required
        mvc.perform(as(post("/api/v1/clients/" + other + "/delete"), partner).contentType(MediaType.APPLICATION_JSON).content(json("{'reason':' '}")))
                .andExpect(status().isBadRequest());
    }
}
