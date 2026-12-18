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
class ClaimCorrectionIntegrationTest extends ApiTestBase {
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
    void aRejectedReportCanBeCorrectedAndKeepsTheEarlierReceipt() throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String c = createClient(lawyer, name(), "Fix");
        String inv = issued(acc, createMatter(lawyer, c, "Fix matter"), 100000);
        String portal = portalLogin(lawyer, c);
        String first = claim(portal, inv, 30000, "BK-WRONG");
        reject(acc, first, "The reference does not match our bank statement");
        mvc.perform(as(get("/api/v1/portal/payment-claims"), portal)).andExpect(jsonPath("$.data[0].status").value("REJECTED")).andExpect(jsonPath("$.data[0].canCorrect").value(true));

        MvcResult made = correct(portal, first, 30000, "MM-4455", null).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("WAITING")).andExpect(jsonPath("$.data.correction").value(true)).andReturn();
        String second = read(made, "$.data.id");
        // the earlier receipt came along as a copy of its own
        assertThat(jdbc.queryForObject("select count(distinct storage_key) from payment_claims where invoice_id = ?::uuid", Integer.class, inv)).isEqualTo(2);
        mvc.perform(as(get("/api/v1/portal/payment-claims/" + second + "/receipt"), portal)).andExpect(status().isOk());
        // the first can no longer be corrected, and staff see why it was turned down
        mvc.perform(as(get("/api/v1/portal/payment-claims"), portal)).andExpect(jsonPath("$.data[?(@.id=='%s')].canCorrect".formatted(first)).value(false));
        mvc.perform(as(get("/api/v1/portal-requests/payment-claims"), acc))
                .andExpect(jsonPath("$.data[?(@.id=='%s')].correctsReason".formatted(second)).value("The reference does not match our bank statement"));
        // finance was told it is a correction
        mvc.perform(as(get("/api/v1/notifications"), acc)).andExpect(jsonPath("$.data.items[0].title").value(org.hamcrest.Matchers.containsString("corrected")));
        // and it is accepted like any other report
        mvc.perform(as(post("/api/v1/portal-requests/payment-claims/" + second + "/accept"), acc)).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("select paid_amount from invoices where id = ?::uuid", Long.class, inv)).isEqualTo(30000);
    }

    @Test
    void aNewReceiptReplacesTheOldOne() throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String c = createClient(lawyer, name(), "New");
        String inv = issued(acc, createMatter(lawyer, c, "New receipt matter"), 50000);
        String portal = portalLogin(lawyer, c);
        String first = claim(portal, inv, 20000, "BK-1");
        reject(acc, first, "Unreadable receipt");
        String second = read(correct(portal, first, 20000, "BK-1", PDF2).andExpect(status().isCreated()).andReturn(), "$.data.id");
        assertThat(jdbc.queryForObject("select receipt_name from payment_claims where id = ?::uuid", String.class, second)).isEqualTo("new-receipt.pdf");
        assertThat(jdbc.queryForObject("select receipt_sha256 from payment_claims where id = ?::uuid", String.class, second))
                .isNotEqualTo(jdbc.queryForObject("select receipt_sha256 from payment_claims where id = ?::uuid", String.class, first));
    }
}
