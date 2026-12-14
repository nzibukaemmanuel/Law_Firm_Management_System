package rw.lexora.documents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import rw.lexora.identity.domain.User;
import rw.lexora.support.ApiTestBase;

/** Every route that accepts a file goes through the scanner, and a blocked file leaves a trace. */
class VirusScanIntegrationTest extends ApiTestBase {
    static final AtomicBoolean DOWN = new AtomicBoolean(false);
    static final byte[] CLEAN = "%PDF-1.4\n1 0 obj<<>>endobj\n%%EOF".getBytes(StandardCharsets.US_ASCII);
    static final byte[] INFECTED = "%PDF-1.4\nEICAR-TEST-FILE\n%%EOF".getBytes(StandardCharsets.US_ASCII);

    @TestConfiguration
    static class Stub {
        @Bean
        @Primary
        VirusScanner stubScanner() {
            return content -> {
                if (DOWN.get()) throw new IOException("scanner down");
                return new String(content, StandardCharsets.ISO_8859_1).contains("EICAR")
                        ? VirusScanner.ScanResult.infected("Test-Signature") : VirusScanner.ScanResult.ok();
            };
        }
    }

    @AfterEach
    void reset() { DOWN.set(false); }

    private String name() { return "Av" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private MvcResult staffUpload(String token, String matterId, byte[] bytes) throws Exception {
        return mvc.perform(as(multipart("/api/v1/documents").file(new MockMultipartFile("file", "a.pdf", "application/pdf", bytes))
                .param("title", "Doc " + name()).param("matterId", matterId), token)).andReturn();
    }

    private long count(String sql, Object... args) { return jdbc.queryForObject(sql, Long.class, args); }

    @Test
    void staffUploadOfAnInfectedFileIsBlockedStoredNowhereAndAudited() throws Exception {
        String lawyer = token(user("LAWYER"));
        String matter = createMatter(lawyer, createClient(lawyer, name(), "Av"), "Scan matter");
        long before = count("select count(*) from audit_log where action = 'UPLOAD_BLOCKED_INFECTED'");

        MvcResult r = staffUpload(lawyer, matter, INFECTED);
        assertThat(r.getResponse().getStatus()).isEqualTo(400);
        assertThat((String) read(r, "$.error.code")).isEqualTo("FILE_INFECTED");
        assertThat(count("select count(*) from documents where matter_id = ?::uuid", matter)).isZero();
        // The audit record survives even though the upload itself was rolled back.
        assertThat(count("select count(*) from audit_log where action = 'UPLOAD_BLOCKED_INFECTED'")).isEqualTo(before + 1);

        assertThat(staffUpload(lawyer, matter, CLEAN).getResponse().getStatus()).isEqualTo(201);
    }

    @Test
    void aNewVersionIsScannedToo() throws Exception {
        String lawyer = token(user("LAWYER"));
        String matter = createMatter(lawyer, createClient(lawyer, name(), "Av"), "Version matter");
        String id = read(staffUpload(lawyer, matter, CLEAN), "$.data.id");
        mvc.perform(as(multipart("/api/v1/documents/" + id + "/versions")
                        .file(new MockMultipartFile("file", "b.pdf", "application/pdf", INFECTED)), lawyer))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("FILE_INFECTED"));
        assertThat(count("select count(*) from document_versions where document_id = ?::uuid", id)).isEqualTo(1);
    }

    @Test
    void whenTheScannerIsDownNothingIsAcceptedUnscanned() throws Exception {
        String lawyer = token(user("LAWYER"));
        String matter = createMatter(lawyer, createClient(lawyer, name(), "Av"), "Down matter");
        DOWN.set(true);
        MvcResult r = staffUpload(lawyer, matter, CLEAN);
        assertThat(r.getResponse().getStatus()).isEqualTo(503);
        assertThat((String) read(r, "$.error.code")).isEqualTo("SCAN_UNAVAILABLE");
        assertThat(count("select count(*) from documents where matter_id = ?::uuid", matter)).isZero();
    }

    @Test
    void aClientUploadIsScannedBeforeItIsHeld() throws Exception {
        String lawyer = token(user("LAWYER"));
        String client = createClient(lawyer, name(), "Av");
        MvcResult inv = mvc.perform(as(post("/api/v1/clients/" + client + "/portal-users"), lawyer).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'email':'c-%s@client.rw','fullName':'Portal Person'}".formatted(UUID.randomUUID())))).andReturn();
        UUID uid = UUID.fromString(read(inv, "$.data.userId"));
        jdbc.update("update users set status = 'ACTIVE', password_hash = ? where id = ?", encoder.encode(PW), uid);
        User u = users.findById(uid).orElseThrow();
        String portal = token(u);

        mvc.perform(as(multipart("/api/v1/portal/uploads").file(new MockMultipartFile("file", "x.pdf", "application/pdf", INFECTED)), portal))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("FILE_INFECTED"));
        assertThat(count("select count(*) from portal_uploads where client_id = ?::uuid", client)).isZero();
        mvc.perform(as(multipart("/api/v1/portal/uploads").file(new MockMultipartFile("file", "x.pdf", "application/pdf", CLEAN)), portal))
                .andExpect(status().isCreated());
    }
}
