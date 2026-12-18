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
import rw.lexora.support.ApiTestBase;

/** The client is told, in the portal, when the firm shares a document or publishes an update; other clients are not. */
class PortalNotificationsIntegrationTest extends ApiTestBase {
    static final byte[] PDF = "%PDF-1.4\n1 0 obj<<>>endobj\ntrailer<<>>\n%%EOF".getBytes(StandardCharsets.US_ASCII);

    private String name() { return "Pn" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private MvcResult postJson(String token, String path, String body) throws Exception {
        return mvc.perform(as(post(path), token).contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn();
    }

    private String portalLogin(String staff, String clientId) throws Exception {
        MvcResult r = postJson(staff, "/api/v1/clients/" + clientId + "/portal-users", "{'email':'c-%s@client.rw','fullName':'Portal Person'}".formatted(UUID.randomUUID()));
        UUID uid = UUID.fromString(read(r, "$.data.userId"));
        jdbc.update("update users set status = 'ACTIVE', password_hash = ? where id = ?", encoder.encode(PW), uid);
        return token(users.findById(uid).orElseThrow());
    }

    private int count(String token, String kind) throws Exception {
        MvcResult r = mvc.perform(as(get("/api/v1/notifications"), token)).andExpect(status().isOk()).andReturn();
        java.util.List<String> kinds = com.jayway.jsonpath.JsonPath.read(r.getResponse().getContentAsString(), "$.data.items[*].kind");
        return (int) kinds.stream().filter(kind::equals).count();
    }

    @Test
    void aSharedDocumentAndAMatterUpdateReachTheClientOnlyWhoseTheyAre() throws Exception {
        String lawyer = token(user("LAWYER"));
        String c = createClient(lawyer, name(), "Notify");
        String other = createClient(lawyer, name(), "Other");
        String matter = createMatter(lawyer, c, "Notify matter");
        String mine = portalLogin(lawyer, c);
        String theirs = portalLogin(lawyer, other);

        String doc = read(mvc.perform(as(multipart("/api/v1/documents").file(new MockMultipartFile("file", "letter.pdf", "application/pdf", PDF))
                .param("title", "Engagement letter").param("matterId", matter), lawyer)).andExpect(status().isCreated()).andReturn(), "$.data.id");
        assertThat(count(mine, "DOCUMENT_SHARED")).isZero();
        postJson(lawyer, "/api/v1/documents/" + doc + "/share", "{'shared':true}");
        assertThat(count(mine, "DOCUMENT_SHARED")).isEqualTo(1);
        postJson(lawyer, "/api/v1/documents/" + doc + "/share", "{'shared':true}"); // sharing again tells no one twice
        assertThat(count(mine, "DOCUMENT_SHARED")).isEqualTo(1);

        postJson(lawyer, "/api/v1/matters/" + matter + "/client-updates", "{'title':'Hearing set','body':'Next month'}");
        assertThat(count(mine, "MATTER_UPDATE")).isEqualTo(1);

        assertThat(count(theirs, "DOCUMENT_SHARED")).isZero();
        assertThat(count(theirs, "MATTER_UPDATE")).isZero();
    }
}
