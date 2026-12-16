package rw.lexora.documents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import rw.lexora.support.ApiTestBase;

/** Word/Excel/PowerPoint preview through a stand-in for the converter service (Gotenberg). */
class OfficePreviewIntegrationTest extends ApiTestBase {
    static final byte[] DOCX = new byte[]{'P', 'K', 3, 4, 1, 2, 3, 4, 5, 6};
    static final byte[] FAKE_PDF = "%PDF-1.4 converted".getBytes(StandardCharsets.US_ASCII);
    static final AtomicReference<String> received = new AtomicReference<>();
    static final AtomicReference<Integer> status = new AtomicReference<>(200);
    static HttpServer converter;

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) throws Exception {
        converter = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        converter.createContext("/forms/libreoffice/convert", ex -> {
            received.set(ex.getRequestMethod() + " " + new String(ex.getRequestBody().readAllBytes(), StandardCharsets.ISO_8859_1));
            int code = status.get();
            byte[] body = code == 200 ? FAKE_PDF : "boom".getBytes(StandardCharsets.US_ASCII);
            ex.sendResponseHeaders(code, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        converter.start();
        r.add("lexora.preview.converter-url", () -> "http://127.0.0.1:" + converter.getAddress().getPort());
    }

    @AfterAll
    static void stop() { if (converter != null) converter.stop(0); }

    private String uploadDocx(String t) throws Exception {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        String client = createClient(t, "Of" + suffix, "Doc");
        String matter = createMatter(t, client, "Office matter");
        return read(mvc.perform(as(multipart("/api/v1/documents").file(new MockMultipartFile("file", "Contract.docx",
                        "application/octet-stream", DOCX)).param("title", "Contract").param("matterId", matter)
                .param("confidentiality", "INTERNAL"), t)).andExpect(status().isCreated()).andReturn(), "$.data.id");
    }

    @Test
    void wordFileIsShownAsAPdfAndTheAccessIsLogged() throws Exception {
        String t = token(user("LAWYER"));
        String id = uploadDocx(t);
        status.set(200);

        mvc.perform(as(get("/api/v1/documents/preview-options"), t)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.officeConversion").value(true));
        var r = mvc.perform(as(get("/api/v1/documents/" + id + "/preview"), t)).andExpect(status().isOk())
                .andExpect(content().contentType("application/pdf"))
                .andExpect(header().string("Content-Security-Policy", "default-src 'none'; sandbox")).andReturn();
        assertThat(r.getResponse().getContentAsByteArray()).isEqualTo(FAKE_PDF);
        assertThat(r.getResponse().getHeader("Content-Disposition")).contains("Contract.pdf").contains("inline");
        assertThat(received.get()).startsWith("POST").contains("name=\"files\"").contains("preview.docx");
        // The original is still downloaded as it was uploaded
        assertThat(mvc.perform(as(get("/api/v1/documents/" + id + "/download"), t)).andReturn().getResponse()
                .getContentAsByteArray()).isEqualTo(DOCX);
        Integer views = jdbc.queryForObject("select count(*) from document_access_log where document_id = ?::uuid and action = 'VIEW'",
                Integer.class, id);
        assertThat(views).isEqualTo(1);
    }

    @Test
    void whenTheConverterFailsTheUserIsToldToDownloadInstead() throws Exception {
        String t = token(user("LAWYER"));
        String id = uploadDocx(t);
        status.set(500);
        mvc.perform(as(get("/api/v1/documents/" + id + "/preview"), t)).andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.error.code").value("PREVIEW_FAILED"));
        status.set(200);
    }

    @Test
    void aUserWithoutDocumentAccessCannotPreview() throws Exception {
        String t = token(user("LAWYER"));
        String id = uploadDocx(t);
        String other = token(user("CLIENT"));
        mvc.perform(as(get("/api/v1/documents/" + id + "/preview"), other)).andExpect(status().isForbidden());
    }
}
