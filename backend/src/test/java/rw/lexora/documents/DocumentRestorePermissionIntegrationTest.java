package rw.lexora.documents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;
import rw.lexora.support.ApiTestBase;

class DocumentRestorePermissionIntegrationTest extends ApiTestBase {
    static final byte[] V1 = "%PDF-1.4 first version\n%%EOF".getBytes(StandardCharsets.US_ASCII);
    static final byte[] V2 = "%PDF-1.4 second version\n%%EOF".getBytes(StandardCharsets.US_ASCII);

    private String name() { return "Vr" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private String newDoc(String t) throws Exception {
        String m = createMatter(t, createClient(t, name(), "Ver"), "Versions");
        return read(mvc.perform(as(multipart("/api/v1/documents").file(new MockMultipartFile("file", "a.pdf", "application/pdf", V1))
                .param("title", "Versioned").param("matterId", m).param("confidentiality", "INTERNAL"), t)).andReturn(), "$.data.id");
    }

    private ResultActions addVersion(String t, String id, byte[] bytes, String comment) throws Exception {
        var req = multipart("/api/v1/documents/" + id + "/versions").file(new MockMultipartFile("file", "a.pdf", "application/pdf", bytes));
        if (comment != null) req = req.param("comment", comment);
        return mvc.perform(as(req, t));
    }

    private ResultActions restore(String t, String id, int version, String body) throws Exception {
        var req = post("/api/v1/documents/" + id + "/versions/" + version + "/restore");
        if (body != null) req = req.contentType(MediaType.APPLICATION_JSON).content(json(body));
        return mvc.perform(as(req, t));
    }

    @Test
    void onlyPeopleWhoCanWriteTheDocumentMayRestore() throws Exception {
        String t = token(user("LAWYER"));
        String id = newDoc(t);
        addVersion(t, id, V2, null).andExpect(status().isCreated());
        restore(token(user("LAWYER")), id, 1, null).andExpect(status().is4xxClientError()); // not on the matter
        restore(token(user("RECEPTIONIST")), id, 1, null).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/documents/" + id + "/versions/1/restore")).andExpect(status().isUnauthorized());
    }
}
