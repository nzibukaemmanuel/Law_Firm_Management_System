package rw.lexora.clients;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import rw.lexora.support.ApiTestBase;

/** A message can be deleted for good by a permitted person; the audit trail keeps who, when and why, never the text. */
class MessageDeletionIntegrationTest extends ApiTestBase {
    private String delete(String token, String client, String message, String body) throws Exception {
        return String.valueOf(mvc.perform(as(post("/api/v1/clients/" + client + "/messages/" + message + "/delete"), token)
                .contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn().getResponse().getStatus());
    }

    @Test
    void deletingAMessageRemovesItKeepsAnAuditEntryAndUnblocksClientDeletion() throws Exception {
        String lawyer = token(user("LAWYER"));
        String partner = token(user("MANAGING_PARTNER"));
        String client = createClient(lawyer, "Msg" + UUID.randomUUID().toString().replace("-", "").substring(0, 10), "Chat");
        mvc.perform(as(post("/api/v1/clients/" + client + "/messages"), lawyer).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'body':'Here is the secret link to join'}"))).andExpect(status().isCreated());
        String message = jdbc.queryForObject("select id::text from messages where client_id = ?::uuid", String.class, client);

        assertThat(delete(lawyer, client, message, "{'reason':'Sent in error'}")).isEqualTo("403"); // no permission
        assertThat(delete(partner, client, message, "{'reason':' '}")).isEqualTo("400");           // a reason is required
        assertThat(delete(partner, client, UUID.randomUUID().toString(), "{'reason':'x'}")).isEqualTo("404");

        // the client cannot be deleted while the message exists
        mvc.perform(as(post("/api/v1/clients/" + client + "/archive"), partner)).andExpect(status().isOk());
        mvc.perform(as(post("/api/v1/clients/" + client + "/delete"), partner).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'reason':'Cleanup'}"))).andExpect(status().isConflict()).andExpect(jsonPath("$.error.message").value(org.hamcrest.Matchers.containsString("1 message")));

        assertThat(delete(partner, client, message, "{'reason':'Sent in error'}")).isEqualTo("200");
        assertThat(jdbc.queryForObject("select count(*) from messages where client_id = ?::uuid", Long.class, client)).isZero();
        mvc.perform(as(get("/api/v1/clients/" + client + "/messages"), partner)).andExpect(jsonPath("$.data.length()").value(0));

        String details = jdbc.queryForObject("select details::text from audit_log where action = 'CLIENT_MESSAGE_DELETED' and entity_id = ?",
                String.class, client);
        assertThat(details).contains("Sent in error").contains(message).contains("STAFF").doesNotContain("secret link");

        mvc.perform(as(post("/api/v1/clients/" + client + "/delete"), partner).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'reason':'Cleanup'}"))).andExpect(status().isAccepted());
    }
}
