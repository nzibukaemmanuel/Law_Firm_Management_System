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

class DocumentDuplicateVersionIntegrationTest extends ApiTestBase {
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
    void identicalUploadIsRefusedButAChangedFileIsAccepted() throws Exception {
        String t = token(user("LAWYER"));
        String id = newDoc(t);
        addVersion(t, id, V1, null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.message").value(org.hamcrest.Matchers.containsString("identical to the current version (v1)")));
        addVersion(t, id, V2, "Edited").andExpect(status().isCreated()).andExpect(jsonPath("$.data.currentVersionNo").value(2));
        addVersion(t, id, V2, null).andExpect(status().isConflict());
    }
}
