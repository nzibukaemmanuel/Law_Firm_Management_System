package rw.lexora.retention;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import rw.lexora.documents.DocumentStorage;
import rw.lexora.support.ApiTestBase;

class RetentionApiIntegrationTest extends ApiTestBase {
    static final byte[] PDF = "%PDF-1.4\n1 0 obj<<>>endobj\ntrailer<<>>\n%%EOF".getBytes(StandardCharsets.US_ASCII);

    @Autowired DocumentStorage storage;
    private String lawyer;
    private String partner;
    private String admin;

    private void people() throws Exception {
        if (lawyer != null) return;
        lawyer = token(user("LAWYER"));
        partner = token(user("MANAGING_PARTNER"));
        admin = token(user("ADMINISTRATOR"));
    }

    private MvcResult post(String token, String path, String body) throws Exception {
        return mvc.perform(as(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path), token)
                .contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn();
    }

    /** A document whose retention ended {@code daysAgo} days ago (negative: ends in the future). */
    private String document(long daysAgo) throws Exception {
        String client = createClient(lawyer, "Ret" + UUID.randomUUID().toString().replace("-", "").substring(0, 10), "Client");
        String matter = createMatter(lawyer, client, "Retention matter");
        MvcResult r = mvc.perform(as(multipart("/api/v1/documents").file(new MockMultipartFile("file", "old.pdf", "application/pdf", PDF))
                .param("title", "Old file " + UUID.randomUUID()).param("matterId", matter).param("confidentiality", "INTERNAL"), lawyer)).andReturn();
        Assertions.assertEquals(201, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        String id = read(r, "$.data.id");
        jdbc.update("update documents set retention_until = ? where id = ?::uuid", java.sql.Date.valueOf(LocalDate.now().minusDays(daysAgo)), id);
        return id;
    }

    private boolean listed(String scope, String id) throws Exception {
        String body = mvc.perform(as(get("/api/v1/retention/documents?scope=" + scope), partner)).andReturn().getResponse().getContentAsString();
        return !((java.util.List<?>) com.jayway.jsonpath.JsonPath.read(body, "$.data[?(@.id=='" + id + "')]")).isEmpty();
    }

    @Test
    void onlyDocumentsPastRetentionAreQueuedAndOnlyForRetentionManagers() throws Exception {
        people();
        String due = document(10);
        String later = document(-30);
        Assertions.assertTrue(listed("due", due));
        Assertions.assertFalse(listed("due", later));
        Assertions.assertTrue(listed("soon", later));
        mvc.perform(as(get("/api/v1/retention/documents"), lawyer)).andExpect(status().isForbidden());
        mvc.perform(as(get("/api/v1/retention/summary"), partner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pastRetention").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1)));
    }

    @Test
    void extendingMustMoveTheDateForwardAndTakesTheDocumentOutOfTheQueue() throws Exception {
        people();
        String id = document(5);
        Assertions.assertEquals("DATE_NOT_LATER", read(post(partner, "/api/v1/retention/documents/" + id + "/extend",
                "{'newDate':'%s','reason':'Earlier'}".formatted(LocalDate.now().minusDays(1))), "$.error.code"));
        MvcResult ok = post(partner, "/api/v1/retention/documents/" + id + "/extend", "{'newDate':'%s','reason':'Client dispute continues'}".formatted(LocalDate.now().plusYears(2)));
        Assertions.assertEquals(200, ok.getResponse().getStatus(), ok.getResponse().getContentAsString());
        Assertions.assertFalse(listed("due", id));
    }

    @Test
    void aLegalHoldBlocksDisposalUntilReleased() throws Exception {
        people();
        String id = document(5);
        Assertions.assertEquals(200, post(partner, "/api/v1/retention/documents/" + id + "/hold", "{'reason':'Litigation notice received'}").getResponse().getStatus());
        Assertions.assertEquals("ALREADY_ON_HOLD", read(post(partner, "/api/v1/retention/documents/" + id + "/hold", "{'reason':'Again'}"), "$.error.code"));
        Assertions.assertTrue(listed("hold", id));
        Assertions.assertFalse(listed("due", id));
        Assertions.assertEquals("LEGAL_HOLD", read(post(partner, "/api/v1/retention/documents/" + id + "/dispose", "{'reason':'Tidy up'}"), "$.error.code"));
        Assertions.assertEquals(200, post(partner, "/api/v1/retention/documents/" + id + "/release-hold", "{'reason':'Matter settled'}").getResponse().getStatus());
        Assertions.assertTrue(listed("due", id));
    }

    @Test
    void disposalNeedsApprovalThenRemovesTheDocumentAndItsFileButKeepsAProofRecord() throws Exception {
        people();
        String id = document(5);
        String key = jdbc.queryForObject("select storage_key from document_versions where document_id = ?::uuid", String.class, id);
        String notDue = document(-10);
        Assertions.assertEquals("RETENTION_NOT_ENDED", read(post(partner, "/api/v1/retention/documents/" + notDue + "/dispose", "{'reason':'Early'}"), "$.error.code"));

        MvcResult r = post(partner, "/api/v1/retention/documents/" + id + "/dispose", "{'reason':'Retention ended, no hold'}");
        Assertions.assertEquals(202, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        String approval = read(r, "$.data.approval.id");
        mvc.perform(as(get("/api/v1/documents/" + id), lawyer)).andExpect(status().isOk()); // nothing is gone yet
        Assertions.assertEquals("ALREADY_PENDING", read(post(partner, "/api/v1/retention/documents/" + id + "/dispose", "{'reason':'Twice'}"), "$.error.code"));
        Assertions.assertEquals("OWN_REQUEST", read(post(partner, "/api/v1/approvals/" + approval + "/approve", "{}"), "$.error.code"));

        MvcResult a = post(admin, "/api/v1/approvals/" + approval + "/approve", "{}");
        Assertions.assertEquals(200, a.getResponse().getStatus(), a.getResponse().getContentAsString());
        mvc.perform(as(get("/api/v1/documents/" + id), lawyer)).andExpect(status().isNotFound());
        Assertions.assertThrows(java.io.IOException.class, () -> storage.open(key).close());
        mvc.perform(as(get("/api/v1/retention/disposals"), partner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].reason").value("Retention ended, no hold"))
                .andExpect(jsonPath("$.data[0].approvedBy").isNotEmpty());
        Assertions.assertEquals(1, jdbc.queryForObject("select count(*) from document_disposals where document_id = ?::uuid", Integer.class, id));
    }
}
