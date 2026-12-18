package rw.lexora.portal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import rw.lexora.support.ApiTestBase;

/** When the client says "I paid" and staff also key the payment in, the same money is not counted twice. */
class ClaimEntryMatchingIntegrationTest extends ApiTestBase {
    static final byte[] PDF = "%PDF-1.4\n1 0 obj<<>>endobj\ntrailer<<>>\n%%EOF".getBytes(StandardCharsets.US_ASCII);

    private String name() { return "Cm" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private MvcResult postJson(String token, String path, String body) throws Exception {
        return mvc.perform(as(post(path), token).contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn();
    }

    private String portalLogin(String staff, String clientId) throws Exception {
        MvcResult r = postJson(staff, "/api/v1/clients/" + clientId + "/portal-users", "{'email':'c-%s@client.rw','fullName':'Portal Person'}".formatted(UUID.randomUUID()));
        UUID uid = UUID.fromString(read(r, "$.data.userId"));
        jdbc.update("update users set status = 'ACTIVE', password_hash = ? where id = ?", encoder.encode(PW), uid);
        return token(users.findById(uid).orElseThrow());
    }

    /** Lawyer, accountant, portal login and an issued invoice of 100,000; the client has reported 40,000 with the given reference. */
    private record Scene(String lawyer, String acc, String portal, String invoice, String claim) {}

    private Scene scene(String reference, long invoiceTotal) throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String c = createClient(lawyer, name(), "Match");
        String matter = createMatter(lawyer, c, "Match matter");
        String inv = read(postJson(acc, "/api/v1/billing/invoices", "{'matterId':'%s','items':[{'description':'Fee','quantity':1,'unitAmount':%d}]}".formatted(matter, invoiceTotal)), "$.data.summary.id");
        postJson(acc, "/api/v1/billing/invoices/" + inv + "/issue", "{}");
        String portal = portalLogin(lawyer, c);
        MvcResult made = mvc.perform(as(multipart("/api/v1/portal/invoices/" + inv + "/payment-claims")
                .file(new MockMultipartFile("receipt", "receipt.pdf", "application/pdf", PDF))
                .param("amount", "40000").param("method", "BANK_TRANSFER").param("reference", reference)
                .param("paidOn", LocalDate.now().toString()), portal)).andReturn();
        assertThat(made.getResponse().getStatus()).isEqualTo(201);
        return new Scene(lawyer, acc, portal, inv, read(made, "$.data.id"));
    }

    private MvcResult staffPays(Scene s, long amount, String reference) throws Exception {
        return postJson(s.acc(), "/api/v1/billing/invoices/" + s.invoice() + "/payments",
                "{'amount':%d,'method':'BANK_TRANSFER','reference':'%s','paidOn':'%s','idempotencyKey':'%s'}".formatted(amount, reference, LocalDate.now(), UUID.randomUUID()));
    }

    private String claimStatus(Scene s) {
        return jdbc.queryForObject("select status from payment_claims where id = ?::uuid", String.class, s.claim());
    }

    private int notices(String token, String kind) throws Exception {
        MvcResult r = mvc.perform(as(get("/api/v1/notifications"), token)).andExpect(status().isOk()).andReturn();
        java.util.List<String> kinds = com.jayway.jsonpath.JsonPath.read(r.getResponse().getContentAsString(), "$.data.items[*].kind");
        return (int) kinds.stream().filter(kind::equals).count();
    }
    @Test
    void aStaffEntryWithTheClientsReferenceSettlesTheirReportInsteadOfDoubling() throws Exception {
        String ref = "BK-" + UUID.randomUUID();
        Scene s = scene(ref, 100000);
        Assertions.assertEquals(200, staffPays(s, 40000, ref.toLowerCase()).getResponse().getStatus());
        assertThat(claimStatus(s)).isEqualTo("ACCEPTED");
        // the client hears that the firm confirmed it, once, and not a second announcement of the same payment
        assertThat(notices(s.portal(), "PAYMENT_CLAIM_ACCEPTED")).isEqualTo(1);
        assertThat(notices(s.portal(), "PAYMENT_RECEIVED")).isZero();
        // the report cannot be accepted again: the money is already in
        mvc.perform(as(post("/api/v1/portal-requests/payment-claims/" + s.claim() + "/accept"), s.acc())).andExpect(status().isConflict());
        mvc.perform(as(get("/api/v1/billing/invoices/" + s.invoice()), s.acc())).andExpect(jsonPath("$.data.summary.paidAmount").value(40000))
                .andExpect(jsonPath("$.data.waitingClaim").doesNotExist());
    }
    @Test
    void aDifferentPaymentLeavesTheReportWaitingAndVisibleToFinanceOnly() throws Exception {
        Scene s = scene("BK-" + UUID.randomUUID(), 100000);
        Assertions.assertEquals(200, staffPays(s, 10000, "BK-" + UUID.randomUUID()).getResponse().getStatus());
        assertThat(claimStatus(s)).isEqualTo("WAITING");
        mvc.perform(as(get("/api/v1/billing/invoices/" + s.invoice()), s.acc())).andExpect(jsonPath("$.data.waitingClaim.amount").value(40000));
        mvc.perform(as(get("/api/v1/billing/invoices/" + s.invoice()), s.lawyer())).andExpect(jsonPath("$.data.waitingClaim").doesNotExist());
    }
    @Test
    void anEntryThatPaysTheInvoiceInFullClosesTheWaitingReport() throws Exception {
        Scene s = scene("BK-" + UUID.randomUUID(), 50000);
        Assertions.assertEquals(200, staffPays(s, 50000, "BK-" + UUID.randomUUID()).getResponse().getStatus());
        assertThat(claimStatus(s)).isEqualTo("REJECTED");
        assertThat(notices(s.portal(), "PAYMENT_CLAIM_REJECTED")).isEqualTo(1);
        mvc.perform(as(get("/api/v1/portal/home"), s.portal())).andExpect(jsonPath("$.data.waitingPayments").value(0));
    }
}
