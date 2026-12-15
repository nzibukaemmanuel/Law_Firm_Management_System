package rw.lexora.documents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.http.MediaType;
import rw.lexora.identity.domain.User;
import rw.lexora.support.ApiTestBase;

class DocumentApiIntegrationTest extends ApiTestBase {
    static final byte[] PDF = "%PDF-1.4\n1 0 obj<<>>endobj\ntrailer<<>>\n%%EOF".getBytes(StandardCharsets.US_ASCII);

    private String name() { return "Dc" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private org.springframework.test.web.servlet.RequestBuilder upload(String token, String matterId, String file, byte[] bytes,
                                                 String confidentiality) {
        return as(multipart("/api/v1/documents").file(new MockMultipartFile("file", file, "application/pdf", bytes))
                .param("title", "Doc " + file).param("matterId", matterId)
                .param("confidentiality", confidentiality), token);
    }

    private String matter(String token) throws Exception {
        return createMatter(token, createClient(token, name(), "Doc"), "Doc matter");
    }

    @Test
    void uploadStoresVersionAndDownloadReturnsSameBytes() throws Exception {
        String t = token(user("LAWYER"));
        String mid = matter(t);
        MvcResult r = mvc.perform(upload(t, mid, "contract.pdf", PDF, "CONFIDENTIAL")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.currentVersionNo").value(1))
                .andExpect(jsonPath("$.data.versions[0].sha256").isNotEmpty()).andReturn();
        String id = read(r, "$.data.id");

        MvcResult dl = mvc.perform(as(get("/api/v1/documents/" + id + "/download"), t)).andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff")).andReturn();
        assertThat(dl.getResponse().getContentAsByteArray()).isEqualTo(PDF);
        assertThat(dl.getResponse().getHeader("Content-Disposition")).contains("attachment");
        // the stored file is not addressable through any public path and the key never reaches the client
        assertThat(r.getResponse().getContentAsString()).doesNotContain("storage");
    }

    @Test
    void newVersionKeepsHistoryAndDownloadCanTargetOldVersion() throws Exception {
        String t = token(user("LAWYER"));
        String id = read(mvc.perform(upload(t, matter(t), "a.pdf", PDF, "INTERNAL")).andReturn(), "$.data.id");
        byte[] v2 = "%PDF-1.7 second".getBytes(StandardCharsets.US_ASCII);
        mvc.perform(as(multipart("/api/v1/documents/" + id + "/versions")
                        .file(new MockMultipartFile("file", "a-v2.pdf", "application/pdf", v2)).param("comment", "Edited"), t))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.currentVersionNo").value(2))
                .andExpect(jsonPath("$.data.versions.length()").value(2));
        assertThat(mvc.perform(as(get("/api/v1/documents/" + id + "/download?version=1"), t)).andReturn()
                .getResponse().getContentAsByteArray()).isEqualTo(PDF);
        assertThat(mvc.perform(as(get("/api/v1/documents/" + id + "/download"), t)).andReturn()
                .getResponse().getContentAsByteArray()).isEqualTo(v2);
    }

    @Test
    void dangerousOrMislabelledFilesAreRejected() throws Exception {
        String t = token(user("LAWYER"));
        String mid = matter(t);
        mvc.perform(upload(t, mid, "run.exe", "MZ binary".getBytes(StandardCharsets.US_ASCII), "INTERNAL"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("FILE_TYPE_NOT_ALLOWED"));
        mvc.perform(upload(t, mid, "fake.pdf", "MZ this is an exe".getBytes(StandardCharsets.US_ASCII), "INTERNAL"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("FILE_CONTENT_MISMATCH"));
        mvc.perform(upload(t, mid, "empty.pdf", new byte[0], "INTERNAL")).andExpect(status().isBadRequest());
    }

    @Test
    void unassignedLawyerCannotSeeOrDownloadDocument() throws Exception {
        String owner = token(user("LAWYER"));
        String other = token(user("LAWYER"));
        String id = read(mvc.perform(upload(owner, matter(owner), "p.pdf", PDF, "CONFIDENTIAL")).andReturn(), "$.data.id");
        mvc.perform(as(get("/api/v1/documents/" + id), other)).andExpect(status().isNotFound());
        mvc.perform(as(get("/api/v1/documents/" + id + "/download"), other)).andExpect(status().isNotFound());
        mvc.perform(as(get("/api/v1/documents/" + id + "/preview"), other)).andExpect(status().isNotFound());
        mvc.perform(as(get("/api/v1/documents"), other)).andExpect(jsonPath("$.data.items.length()")
                .value(org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem(id))));
    }

    @Test
    void receptionistHasNoDocumentAccess() throws Exception {
        String owner = token(user("LAWYER"));
        String id = read(mvc.perform(upload(owner, matter(owner), "r.pdf", PDF, "GENERAL")).andReturn(), "$.data.id");
        String rec = token(user("RECEPTIONIST"));
        mvc.perform(as(get("/api/v1/documents/" + id + "/download"), rec)).andExpect(status().isForbidden());
    }

    @Test
    void highlyConfidentialNeedsUploaderLeadOrExplicitGrant() throws Exception {
        User leadUser = user("LAWYER");
        User second = user("LAWYER");
        String lead = token(leadUser);
        String mid = matter(lead);
        // add a second lawyer to the matter, then the lead uploads a highly confidential file
        mvc.perform(as(put("/api/v1/matters/" + mid + "/lawyers"), lead).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'leadUserId':'%s','supportingUserIds':['%s']}".formatted(leadUser.getId(), second.getId()))))
                .andExpect(status().isOk());
        String id = read(mvc.perform(upload(lead, mid, "hc.pdf", PDF, "HIGHLY_CONFIDENTIAL")).andReturn(), "$.data.id");

        String sec = token(second);
        String mp = token(user("MANAGING_PARTNER"));
        mvc.perform(as(get("/api/v1/documents/" + id), sec)).andExpect(status().isNotFound());   // assigned, but not enough
        mvc.perform(as(get("/api/v1/documents/" + id), mp)).andExpect(status().isNotFound());    // firm-wide reader, no grant

        mvc.perform(as(put("/api/v1/documents/" + id + "/permissions"), sec).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'userIds':[]}"))).andExpect(status().isNotFound());               // cannot grant what they cannot see
        mvc.perform(as(put("/api/v1/documents/" + id + "/permissions"), lead).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'userIds':['%s']}".formatted(second.getId())))).andExpect(status().isOk());
        mvc.perform(as(get("/api/v1/documents/" + id + "/download"), sec)).andExpect(status().isOk());
    }

    @Test
    void everyAccessIsLoggedAndVisibleToTheUploader() throws Exception {
        String t = token(user("LAWYER"));
        String id = read(mvc.perform(upload(t, matter(t), "l.pdf", PDF, "INTERNAL")).andReturn(), "$.data.id");
        mvc.perform(as(get("/api/v1/documents/" + id + "/download"), t)).andExpect(status().isOk());
        mvc.perform(as(get("/api/v1/documents/" + id + "/preview"), t)).andExpect(status().isOk());
        mvc.perform(as(get("/api/v1/documents/" + id + "/access-log"), t)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].action").value(org.hamcrest.Matchers.hasItems("UPLOAD", "DOWNLOAD", "VIEW")));
    }

    @Test
    void officeFilesCannotBePreviewedInlineButTextCan() throws Exception {
        String t = token(user("LAWYER"));
        String id = read(mvc.perform(as(multipart("/api/v1/documents")
                .file(new MockMultipartFile("file", "n.docx", "application/octet-stream", new byte[] {'P', 'K', 3, 4, 0, 0}))
                .param("title", "Note").param("matterId", matter(t)), t)).andExpect(status().isCreated()).andReturn(), "$.data.id");
        mvc.perform(as(get("/api/v1/documents/" + id + "/preview"), t)).andExpect(status().isUnsupportedMediaType());
        String text = read(mvc.perform(as(multipart("/api/v1/documents")
                .file(new MockMultipartFile("file", "n.txt", "text/plain", "hello".getBytes(StandardCharsets.UTF_8)))
                .param("title", "Plain").param("matterId", matter(t)), t)).andExpect(status().isCreated()).andReturn(), "$.data.id");
        mvc.perform(as(get("/api/v1/documents/" + text + "/preview"), t)).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/plain")).andExpect(content().string("hello"));
        mvc.perform(as(get("/api/v1/documents/" + id + "/download"), t)).andExpect(status().isOk());
    }

    @Test
    void highlyConfidentialCannotBeSharedWithClient() throws Exception {
        String t = token(user("LAWYER"));
        String id = read(mvc.perform(upload(t, matter(t), "s.pdf", PDF, "HIGHLY_CONFIDENTIAL")).andReturn(), "$.data.id");
        mvc.perform(as(post("/api/v1/documents/" + id + "/share"), t).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'shared':true}"))).andExpect(status().isConflict());
    }

    @Test
    void uploadRequiresDocumentWritePermission() throws Exception {
        String lawyer = token(user("LAWYER"));
        String mid = matter(lawyer);
        String acct = token(user("ACCOUNTANT"));
        mvc.perform(upload(acct, mid, "x.pdf", PDF, "INTERNAL")).andExpect(status().isForbidden());
    }
}
