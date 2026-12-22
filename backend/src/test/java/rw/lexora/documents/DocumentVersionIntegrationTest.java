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

class DocumentVersionIntegrationTest extends ApiTestBase {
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
    void restoringAnEarlierVersionAddsItAsTheNewestAndKeepsHistory() throws Exception {
        String t = token(user("LAWYER"));
        String id = newDoc(t);
        addVersion(t, id, V2, "Edited").andExpect(status().isCreated());
        restore(t, id, 1, "{'comment':'Client preferred the first draft'}").andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.currentVersionNo").value(3))
                .andExpect(jsonPath("$.data.versions.length()").value(3))
                .andExpect(jsonPath("$.data.versions[?(@.versionNo==3)].comment").value("Client preferred the first draft"));
        assertThat(mvc.perform(as(get("/api/v1/documents/" + id + "/download"), t)).andReturn().getResponse().getContentAsByteArray()).isEqualTo(V1);
        assertThat(mvc.perform(as(get("/api/v1/documents/" + id + "/download?version=2"), t)).andReturn().getResponse().getContentAsByteArray()).isEqualTo(V2);
        // the restored copy has its own stored file, so removing one never affects the other
        Integer keys = jdbc.queryForObject("select count(distinct storage_key) from document_versions where document_id = ?::uuid", Integer.class, id);
        assertThat(keys).isEqualTo(3);
        Integer audited = jdbc.queryForObject("select count(*) from audit_log where action = 'DOCUMENT_VERSION_RESTORED' and entity_id = ?", Integer.class, id);
        assertThat(audited).isEqualTo(1);
    }

    @Test
    void defaultCommentNamesTheVersionRestored() throws Exception {
        String t = token(user("LAWYER"));
        String id = newDoc(t);
        addVersion(t, id, V2, null).andExpect(status().isCreated());
        restore(t, id, 1, null).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.versions[?(@.versionNo==3)].comment").value("Restored from version 1"));
    }

    @Test
    void currentMissingAndQuarantinedVersionsCannotBeRestored() throws Exception {
        String t = token(user("LAWYER"));
        String id = newDoc(t);
        addVersion(t, id, V2, null).andExpect(status().isCreated());
        restore(t, id, 2, null).andExpect(status().isConflict());
        restore(t, id, 9, null).andExpect(status().isNotFound());
        jdbc.update("update document_versions set scan_status = 'QUARANTINED', scanned_at = now() where document_id = ?::uuid and version_no = 1", id);
        restore(t, id, 1, null).andExpect(status().isLocked());
    }
}
