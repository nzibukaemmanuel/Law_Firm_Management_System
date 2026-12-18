package rw.lexora.portal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import rw.lexora.identity.domain.User;
import rw.lexora.support.ApiTestBase;

/** A client whose payment report was turned down corrects it and sends it again. */
class ClaimCorrectionRulesIntegrationTest extends ApiTestBase {
    static final byte[] PDF = "%PDF-1.4\n1 0 obj<<>>endobj\ntrailer<<>>\n%%EOF".getBytes(StandardCharsets.US_ASCII);
    static final byte[] PDF2 = "%PDF-1.4\n2 0 obj<<>>endobj\ntrailer<<>>\n%%EOF".getBytes(StandardCharsets.US_ASCII);

    private String name() { return "Cc" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private MvcResult postJson(String token, String path, String body) throws Exception {
        return mvc.perform(as(post(path), token).contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn();
    }

    private String portalLogin(String staff, String clientId) throws Exception {
        MvcResult r = postJson(staff, "/api/v1/clients/" + clientId + "/portal-users", "{'email':'c-%s@client.rw','fullName':'Portal Person'}".formatted(UUID.randomUUID()));
        UUID uid = UUID.fromString(read(r, "$.data.userId"));
        jdbc.update("update users set status = 'ACTIVE', password_hash = ? where id = ?", encoder.encode(PW), uid);
        User u = users.findById(uid).orElseThrow();
        return token(u);
    }

    private String issued(String acc, String matter, long amount) throws Exception {
        String id = read(postJson(acc, "/api/v1/billing/invoices", "{'matterId':'%s','items':[{'description':'Fee','quantity':1,'unitAmount':%d}]}".formatted(matter, amount)), "$.data.summary.id");
        postJson(acc, "/api/v1/billing/invoices/" + id + "/issue", "{}");
        return id;
    }

    private String claim(String token, String invoice, long amount, String reference) throws Exception {
        MvcResult r = mvc.perform(as(multipart("/api/v1/portal/invoices/" + invoice + "/payment-claims")
                .file(new MockMultipartFile("receipt", "receipt.pdf", "application/pdf", PDF))
                .param("amount", String.valueOf(amount)).param("method", "BANK_TRANSFER").param("reference", reference).param("paidOn", LocalDate.now().toString()), token)).andReturn();
        return read(r, "$.data.id");
    }

    private ResultActions correct(String token, String claim, long amount, String reference, byte[] newReceipt) throws Exception {
        var req = multipart("/api/v1/portal/payment-claims/" + claim + "/correct").param("amount", String.valueOf(amount)).param("method", "MOBILE_MONEY")
                .param("paidOn", LocalDate.now().toString());
        if (reference != null) req = req.param("reference", reference);
        if (newReceipt != null) req = req.file(new MockMultipartFile("receipt", "new-receipt.pdf", "application/pdf", newReceipt));
        return mvc.perform(as(req, token));
    }

    private void reject(String acc, String claim, String why) throws Exception {
        mvc.perform(as(post("/api/v1/portal-requests/payment-claims/" + claim + "/reject"), acc).contentType(MediaType.APPLICATION_JSON).content(json("{'reason':'" + why + "'}")))
                .andExpect(status().isNoContent());
    }

    @Test
    void onlyARejectedReportOfYoursCanBeCorrectedAndOnlyOnce() throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String c = createClient(lawyer, name(), "Rules");
        String inv = issued(acc, createMatter(lawyer, c, "Rules matter"), 80000);
        String portal = portalLogin(lawyer, c);
        String other = portalLogin(lawyer, createClient(lawyer, name(), "Other"));
        String first = claim(portal, inv, 10000, "BK-9");
        correct(portal, first, 10000, "BK-9", null).andExpect(status().isConflict()); // still waiting
        reject(acc, first, "Not received");
        correct(other, first, 10000, "BK-9", null).andExpect(status().isNotFound()); // someone else's report
        correct(portal, first, 99999999, "BK-9", null).andExpect(status().isBadRequest()); // more than the balance
        correct(portal, first, 10000, "BK-9", null).andExpect(status().isCreated());
        reject(acc, read(mvc.perform(as(get("/api/v1/portal/payment-claims"), portal)).andReturn(), "$.data[0].id"), "Still wrong");
        correct(portal, first, 10000, "BK-9", null).andExpect(status().isConflict()); // already corrected once
        mvc.perform(post("/api/v1/portal/payment-claims/" + first + "/correct").param("amount", "1")).andExpect(status().isUnauthorized());
        correct(token(user("LAWYER")), first, 10000, "BK-9", null).andExpect(status().isForbidden());
    }

    @Test
    void aCorrectionWithTheSameReferenceIsNotFlaggedAsADuplicateOfItself() throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String c = createClient(lawyer, name(), "Dup");
        String inv = issued(acc, createMatter(lawyer, c, "Dup matter"), 60000);
        String portal = portalLogin(lawyer, c);
        String ref = "BK-" + UUID.randomUUID();
        String first = claim(portal, inv, 10000, ref);
        reject(acc, first, "Wrong amount");
        String second = read(correct(portal, first, 12000, ref, null).andExpect(status().isCreated()).andReturn(), "$.data.id");
        mvc.perform(as(get("/api/v1/portal-requests/payment-claims"), acc)).andExpect(jsonPath("$.data[?(@.id=='%s')].duplicateReference".formatted(second)).value(false));
    }
}
