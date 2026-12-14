package rw.lexora.documents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import rw.lexora.support.ApiTestBase;

/** Stored files are re-scanned; an infected one is quarantined, cannot be opened, and can be released with a reason. */
class DocumentRescanIntegrationTest extends ApiTestBase {
    static final byte[] CLEAN = "%PDF-1.4\n1 0 obj<<>>endobj\n%%EOF".getBytes(StandardCharsets.US_ASCII);
    static final byte[] INFECTED = "%PDF-1.4\nEICAR-TEST-FILE\n%%EOF".getBytes(StandardCharsets.US_ASCII);

    @TestConfiguration
    static class Stub {
        @Bean
        @Primary
        VirusScanner rescanStub() {
            return content -> new String(content, StandardCharsets.ISO_8859_1).contains("EICAR")
                    ? VirusScanner.ScanResult.infected("Test-Signature") : VirusScanner.ScanResult.ok();
        }
    }

    @Autowired DocumentStorage storage;

    @Test
    void infectedStoredFileIsQuarantinedThenReleasedByAnAdministrator() throws Exception {
        String lawyer = token(user("LAWYER"));
        String admin = token(user("ADMINISTRATOR"));
        String matter = createMatter(lawyer, createClient(lawyer, "Rs" + UUID.randomUUID().toString().substring(0, 8), "Re"), "Rescan matter");
        String body = mvc.perform(as(multipart("/api/v1/documents").file(new MockMultipartFile("file", "a.pdf", "application/pdf", CLEAN))
                .param("title", "Rescan doc").param("matterId", matter), lawyer))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String docId = JsonPath.read(body, "$.data.id");
        String key = jdbc.queryForObject("select storage_key from document_versions where document_id = ?::uuid", String.class, docId);
        mvc.perform(as(get("/api/v1/documents/" + docId + "/download"), lawyer)).andExpect(status().isOk());

        // the stored bytes are later found to be bad (e.g. signatures improved)
        storage.store(key, INFECTED);
        mvc.perform(as(post("/api/v1/document-quarantine/rescan"), admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.quarantined").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1)));

        assertThat(jdbc.queryForObject("select scan_status from document_versions where document_id = ?::uuid", String.class, docId))
                .isEqualTo("QUARANTINED");
        mvc.perform(as(get("/api/v1/documents/" + docId + "/download"), lawyer)).andExpect(status().isLocked())
                .andExpect(jsonPath("$.error.code").value("FILE_QUARANTINED"));
        assertThat(jdbc.queryForObject("select count(*) from audit_log where action = 'DOCUMENT_QUARANTINED' and entity_id = ?",
                Long.class, docId)).isEqualTo(1L);

        String list = mvc.perform(as(get("/api/v1/document-quarantine"), admin)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        java.util.List<String> ids = JsonPath.read(list, "$.data[?(@.documentId=='" + docId + "')].versionId");
        String versionId = ids.get(0);

        mvc.perform(as(get("/api/v1/document-quarantine"), lawyer)).andExpect(status().isForbidden());
        mvc.perform(as(post("/api/v1/document-quarantine/" + versionId + "/release"), lawyer).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'reason':'x'}"))).andExpect(status().isForbidden());
        mvc.perform(as(post("/api/v1/document-quarantine/" + versionId + "/release"), admin).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'reason':''}"))).andExpect(status().isBadRequest());
        mvc.perform(as(post("/api/v1/document-quarantine/" + versionId + "/release"), admin).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'reason':'Confirmed false positive by IT'}"))).andExpect(status().isOk());
        mvc.perform(as(get("/api/v1/documents/" + docId + "/download"), lawyer)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select count(*) from audit_log where action = 'DOCUMENT_QUARANTINE_RELEASED' and entity_id = ?",
                Long.class, docId)).isEqualTo(1L);
    }
}
