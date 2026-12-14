package rw.lexora.identity.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import rw.lexora.support.ApiTestBase;

/** Only the Administrator may open highly confidential documents and change matters they are not assigned to. */
class AdministratorOverrideIntegrationTest extends ApiTestBase {
    private static final byte[] PDF = "%PDF-1.4\n1 0 obj<<>>endobj\n%%EOF".getBytes(StandardCharsets.US_ASCII);

    private String uploadHighlyConfidential(String token, String matterId) throws Exception {
        return read(mvc.perform(as(multipart("/api/v1/documents").file(new MockMultipartFile("file", "hc.pdf", "application/pdf", PDF))
                .param("title", "Secret").param("matterId", matterId).param("confidentiality", "HIGHLY_CONFIDENTIAL"), token))
                .andExpect(status().isCreated()).andReturn(), "$.data.id");
    }

    @Test
    void administratorOpensHighlyConfidentialDocumentsAndItIsAudited() throws Exception {
        String lawyer = token(user("LAWYER"));
        String matter = createMatter(lawyer, createClient(lawyer, "Ov" + UUID.randomUUID().toString().substring(0, 8), "Ov"), "Override matter");
        String doc = uploadHighlyConfidential(lawyer, matter);
        String admin = token(user("ADMINISTRATOR"));
        String partner = token(user("MANAGING_PARTNER"));

        mvc.perform(as(get("/api/v1/documents/" + doc), partner)).andExpect(status().isNotFound());   // unchanged for others
        mvc.perform(as(get("/api/v1/documents/" + doc), admin)).andExpect(status().isOk());
        mvc.perform(as(get("/api/v1/documents/" + doc + "/download"), admin)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select count(*) from audit_log where action = 'DOCUMENT_CONFIDENTIAL_OVERRIDE' and entity_id = ?",
                Long.class, doc)).isEqualTo(1L);

        // the uploader opening their own file is not an override
        mvc.perform(as(get("/api/v1/documents/" + doc + "/download"), lawyer)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select count(*) from audit_log where action = 'DOCUMENT_CONFIDENTIAL_OVERRIDE' and entity_id = ?",
                Long.class, doc)).isEqualTo(1L);
    }

    @Test
    void administratorChangesAnyMatterButOtherRolesStillNeedAnAssignment() throws Exception {
        String lawyer = token(user("LAWYER"));
        String matter = createMatter(lawyer, createClient(lawyer, "Ow" + UUID.randomUUID().toString().substring(0, 8), "Ow"), "Edit me");
        String category = jdbc.queryForObject("select id::text from matter_categories limit 1", String.class);
        String body = json("{'title':'Edited by admin','categoryId':'%s','priority':'MEDIUM'}".formatted(category));

        mvc.perform(as(put("/api/v1/matters/" + matter), token(user("ADMINISTRATOR"))).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.title").value("Edited by admin"));
        mvc.perform(as(put("/api/v1/matters/" + matter), token(user("LAWYER"))).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNotFound());
    }
}
