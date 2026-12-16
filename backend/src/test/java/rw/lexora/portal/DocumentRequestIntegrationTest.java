package rw.lexora.portal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import rw.lexora.identity.domain.User;
import rw.lexora.support.ApiTestBase;

/** A lawyer asks the client for a document; the client uploads against it; staff review decides whether it is done. */
class DocumentRequestIntegrationTest extends ApiTestBase {
    static final byte[] PDF = "%PDF-1.4\n1 0 obj<<>>endobj\n%%EOF".getBytes(StandardCharsets.US_ASCII);

    private String name() { return "Dr" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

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

    private MvcResult sendFor(String portal, String requestId) throws Exception {
        var req = multipart("/api/v1/portal/uploads").file(new MockMultipartFile("file", "deed.pdf", "application/pdf", PDF));
        if (requestId != null) req.param("requestId", requestId);
        return mvc.perform(as(req, portal)).andReturn();
    }

    private String statusOf(String lawyer, String clientId, String requestId) throws Exception {
        java.util.List<String> found = read(mvc.perform(as(get("/api/v1/clients/" + clientId + "/document-requests"), lawyer)).andReturn(),
                "$.data[?(@.id=='" + requestId + "')].status");
        return found.get(0);
    }

    @Test
    void requestUploadRejectUploadAgainAcceptFulfils() throws Exception {
        String lawyer = token(user("LAWYER"));
        String c = createClient(lawyer, name(), "Req");
        String matter = createMatter(lawyer, c, "Req matter");
        String portal = portalLogin(lawyer, c);
        String due = LocalDate.now().plusDays(7).toString();

        String id = read(postJson(lawyer, "/api/v1/clients/" + c + "/document-requests",
                "{'title':'Title deed','description':'A scan is fine','dueDate':'%s','matterId':'%s'}".formatted(due, matter)), "$.data.id");
        mvc.perform(as(get("/api/v1/portal/document-requests"), portal)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].title").value("Title deed")).andExpect(jsonPath("$.data[0].status").value("OPEN"))
                .andExpect(jsonPath("$.data[0].overdue").value(false));

        MvcResult up = sendFor(portal, id);
        assertThat(up.getResponse().getStatus()).isEqualTo(201);
        String uploadId = read(up, "$.data.id");
        assertThat(statusOf(lawyer, c, id)).isEqualTo("SUBMITTED");
        assertThat(sendFor(portal, id).getResponse().getStatus()).isEqualTo(409);   // already sent, waiting for review

        postJson(lawyer, "/api/v1/portal-requests/uploads/" + uploadId + "/reject", "{'reason':'Blurry'}");
        assertThat(statusOf(lawyer, c, id)).isEqualTo("OPEN");                       // asked again

        String second = read(sendFor(portal, id), "$.data.id");
        postJson(lawyer, "/api/v1/portal-requests/uploads/" + second + "/accept", "{'title':'Title deed'}");
        assertThat(statusOf(lawyer, c, id)).isEqualTo("FULFILLED");
        mvc.perform(as(get("/api/v1/portal/document-requests"), portal)).andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    void aClientCannotAnswerSomeoneElsesRequestAndStaffRulesHold() throws Exception {
        String lawyer = token(user("LAWYER"));
        String c1 = createClient(lawyer, name(), "One");
        String c2 = createClient(lawyer, name(), "Two");
        String portal2 = portalLogin(lawyer, c2);
        String id = read(postJson(lawyer, "/api/v1/clients/" + c1 + "/document-requests", "{'title':'Passport'}"), "$.data.id");

        assertThat(sendFor(portal2, id).getResponse().getStatus()).isEqualTo(404);
        mvc.perform(as(get("/api/v1/portal/document-requests"), portal2)).andExpect(jsonPath("$.data.length()").value(0));

        // another client's matter, a past due date and a client can't create requests
        String m2 = createMatter(lawyer, c2, "Other");
        assertThat(postJson(lawyer, "/api/v1/clients/" + c1 + "/document-requests", "{'title':'x','matterId':'%s'}".formatted(m2))
                .getResponse().getStatus()).isEqualTo(400);
        assertThat(postJson(lawyer, "/api/v1/clients/" + c1 + "/document-requests",
                "{'title':'x','dueDate':'%s'}".formatted(LocalDate.now().minusDays(1))).getResponse().getStatus()).isEqualTo(400);
        assertThat(postJson(portal2, "/api/v1/clients/" + c2 + "/document-requests", "{'title':'x'}").getResponse().getStatus()).isEqualTo(403);

        mvc.perform(as(post("/api/v1/clients/" + c1 + "/document-requests/" + id + "/cancel"), lawyer)).andExpect(status().isNoContent());
        mvc.perform(as(post("/api/v1/clients/" + c1 + "/document-requests/" + id + "/cancel"), lawyer)).andExpect(status().isConflict());
    }
}
