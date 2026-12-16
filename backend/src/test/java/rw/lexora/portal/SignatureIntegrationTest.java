package rw.lexora.portal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import rw.lexora.identity.domain.User;
import rw.lexora.support.ApiTestBase;

/** A client accepts a document online; the firm keeps the evidence. */
class SignatureIntegrationTest extends ApiTestBase {
    static final byte[] PDF = "%PDF-1.4\n1 0 obj<<>>endobj\ntrailer<<>>\n%%EOF".getBytes(StandardCharsets.US_ASCII);

    private String name() { return "Sg" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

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

    private String document(String staff, String matterId, boolean share) throws Exception {
        MvcResult r = mvc.perform(as(multipart("/api/v1/documents").file(new MockMultipartFile("file", "deal.pdf", "application/pdf", PDF))
                .param("title", "Agreement " + name()).param("matterId", matterId).param("confidentiality", "CONFIDENTIAL"), staff)).andReturn();
        String id = read(r, "$.data.id");
        if (share) postJson(staff, "/api/v1/documents/" + id + "/share", "{'shared':true}");
        return id;
    }

    @Test
    void acceptingRecordsWhoWhenAndWhatExactly() throws Exception {
        String lawyer = token(user("LAWYER"));
        String client = createClient(lawyer, name(), "Sign");
        String matter = createMatter(lawyer, client, "Deal");
        String portal = portalLogin(lawyer, client);
        String doc = document(lawyer, matter, true);

        // a document that is not shared cannot be sent for acceptance
        String hidden = document(lawyer, matter, false);
        assertThat(postJson(lawyer, "/api/v1/clients/" + client + "/signature-requests", "{'documentId':'" + hidden + "'}").getResponse().getStatus()).isEqualTo(400);
        mvc.perform(as(get("/api/v1/clients/" + client + "/signature-requests/candidates"), lawyer))
                .andExpect(jsonPath("$.data[?(@.id=='" + doc + "')]").isNotEmpty()).andExpect(jsonPath("$.data[?(@.id=='" + hidden + "')]").isEmpty());

        MvcResult sent = postJson(lawyer, "/api/v1/clients/" + client + "/signature-requests", "{'documentId':'" + doc + "','message':'Please read and accept'}");
        assertThat(sent.getResponse().getStatus()).isEqualTo(201);
        String id = read(sent, "$.data.id");
        assertThat(postJson(lawyer, "/api/v1/clients/" + client + "/signature-requests", "{'documentId':'" + doc + "'}").getResponse().getStatus()).isEqualTo(409);

        mvc.perform(as(get("/api/v1/portal/signature-requests"), portal)).andExpect(jsonPath("$.data[0].status").value("PENDING"))
                .andExpect(jsonPath("$.data[0].message").value("Please read and accept"));
        assertThat(mvc.perform(as(get("/api/v1/portal/signature-requests/" + id + "/document"), portal)).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsByteArray()).isEqualTo(PDF);

        // must type a name and confirm
        assertThat(postJson(portal, "/api/v1/portal/signature-requests/" + id + "/sign", "{'typedName':'Al','confirm':true}").getResponse().getStatus()).isEqualTo(400);
        assertThat(postJson(portal, "/api/v1/portal/signature-requests/" + id + "/sign", "{'typedName':'Alice Uwase','confirm':false}").getResponse().getStatus()).isEqualTo(400);
        assertThat(postJson(portal, "/api/v1/portal/signature-requests/" + id + "/sign", "{'typedName':'Alice Uwase','confirm':true}").getResponse().getStatus()).isEqualTo(200);

        mvc.perform(as(get("/api/v1/clients/" + client + "/signature-requests"), lawyer))
                .andExpect(jsonPath("$.data[0].status").value("SIGNED")).andExpect(jsonPath("$.data[0].signedName").value("Alice Uwase"))
                .andExpect(jsonPath("$.data[0].signedAt").exists()).andExpect(jsonPath("$.data[0].sha256").isNotEmpty());
        assertThat(jdbc.queryForObject("select signed_ip from signature_requests where id = ?::uuid", String.class, id)).isNotBlank();
        assertThat(jdbc.queryForObject("select count(*) from audit_log where action = 'DOCUMENT_ACCEPTED_ONLINE' and entity_id = ?", Integer.class, doc)).isEqualTo(1);
        // answered once only
        assertThat(postJson(portal, "/api/v1/portal/signature-requests/" + id + "/sign", "{'typedName':'Alice Uwase','confirm':true}").getResponse().getStatus()).isEqualTo(409);
        assertThat(postJson(portal, "/api/v1/portal/signature-requests/" + id + "/decline", "{'reason':'no'}").getResponse().getStatus()).isEqualTo(409);
    }

    @Test
    void declineCancelAndIsolation() throws Exception {
        String lawyer = token(user("LAWYER"));
        String client = createClient(lawyer, name(), "Dec");
        String matter = createMatter(lawyer, client, "Deal2");
        String portal = portalLogin(lawyer, client);
        String other = portalLogin(lawyer, createClient(lawyer, name(), "Oth"));
        String doc = document(lawyer, matter, true);

        String id = read(postJson(lawyer, "/api/v1/clients/" + client + "/signature-requests", "{'documentId':'" + doc + "'}"), "$.data.id");
        // another client sees nothing and cannot read or answer it
        mvc.perform(as(get("/api/v1/portal/signature-requests"), other)).andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(as(get("/api/v1/portal/signature-requests/" + id + "/document"), other)).andExpect(status().isNotFound());
        assertThat(postJson(other, "/api/v1/portal/signature-requests/" + id + "/sign", "{'typedName':'Mallory X','confirm':true}").getResponse().getStatus()).isEqualTo(404);
        // staff cannot use the portal side, a receptionist cannot ask
        mvc.perform(as(get("/api/v1/portal/signature-requests"), lawyer)).andExpect(status().isForbidden());
        assertThat(postJson(portal, "/api/v1/clients/" + client + "/signature-requests", "{'documentId':'" + doc + "'}").getResponse().getStatus()).isEqualTo(403);

        assertThat(postJson(portal, "/api/v1/portal/signature-requests/" + id + "/decline", "{}").getResponse().getStatus()).isEqualTo(400);
        assertThat(postJson(portal, "/api/v1/portal/signature-requests/" + id + "/decline", "{'reason':'Wrong amount'}").getResponse().getStatus()).isEqualTo(200);
        mvc.perform(as(get("/api/v1/clients/" + client + "/signature-requests"), lawyer)).andExpect(jsonPath("$.data[0].status").value("DECLINED"))
                .andExpect(jsonPath("$.data[0].declineReason").value("Wrong amount"));

        // ask again, then withdraw before the client answers
        String again = read(postJson(lawyer, "/api/v1/clients/" + client + "/signature-requests", "{'documentId':'" + doc + "'}"), "$.data.id");
        mvc.perform(as(post("/api/v1/clients/" + client + "/signature-requests/" + again + "/cancel"), lawyer)).andExpect(status().isNoContent());
        assertThat(postJson(portal, "/api/v1/portal/signature-requests/" + again + "/sign", "{'typedName':'Alice Uwase','confirm':true}").getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    void aChangedDocumentCannotBeAcceptedOnOldTerms() throws Exception {
        String lawyer = token(user("LAWYER"));
        String client = createClient(lawyer, name(), "Chg");
        String matter = createMatter(lawyer, client, "Deal3");
        String portal = portalLogin(lawyer, client);
        String doc = document(lawyer, matter, true);
        String id = read(postJson(lawyer, "/api/v1/clients/" + client + "/signature-requests", "{'documentId':'" + doc + "'}"), "$.data.id");
        // the checksum the firm recorded no longer matches the stored version
        jdbc.update("update signature_requests set sha256 = repeat('0', 64) where id = ?::uuid", id);
        assertThat(postJson(portal, "/api/v1/portal/signature-requests/" + id + "/sign", "{'typedName':'Alice Uwase','confirm':true}").getResponse().getStatus()).isEqualTo(409);
        assertThat(jdbc.queryForObject("select status from signature_requests where id = ?::uuid", String.class, id)).isEqualTo("PENDING");
    }
}
