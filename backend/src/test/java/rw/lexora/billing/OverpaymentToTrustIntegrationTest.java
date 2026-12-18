package rw.lexora.billing;

import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import rw.lexora.support.ApiTestBase;

/** Money received above an invoice balance is refused, or kept in the client trust account when staff say so. */
class OverpaymentToTrustIntegrationTest extends ApiTestBase {
    private String name() { return "Ov" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private MvcResult post(String token, String path, String body) throws Exception {
        return mvc.perform(as(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path), token)
                .contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn();
    }

    /** An issued invoice of 100,000; returns {accountant token, invoice id}. */
    private String[] issued() throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String matter = createMatter(lawyer, createClient(lawyer, name(), "Over"), "Overpay matter");
        String inv = read(post(acc, "/api/v1/billing/invoices", "{'matterId':'%s','items':[{'description':'Fee','quantity':1,'unitAmount':100000}]}".formatted(matter)), "$.data.summary.id");
        post(acc, "/api/v1/billing/invoices/" + inv + "/issue", "{}");
        return new String[] {acc, inv};
    }

    private MvcResult pay(String[] s, long amount, long withheld, String extra) throws Exception {
        String cert = withheld > 0 ? ",'whtCertificate':'RRA-9'" : "";
        return post(s[0], "/api/v1/billing/invoices/" + s[1] + "/payments",
                ("{'amount':%d,'withheldAmount':%d%s,'method':'BANK_TRANSFER','reference':'BK-%s','paidOn':'%s','idempotencyKey':'%s'%s}")
                        .formatted(amount, withheld, cert, UUID.randomUUID(), LocalDate.now(), UUID.randomUUID(), extra));
    }

    private long trustBalance(String invoice) {
        Long b = jdbc.queryForObject("select coalesce((select balance from trust_accounts where client_id = (select client_id from invoices where id = ?::uuid)), 0)", Long.class, invoice);
        return b == null ? 0 : b;
    }
    @Test
    void anOverpaymentIsStillRefusedUnlessStaffAskForTrust() throws Exception {
        String[] s = issued();
        MvcResult r = pay(s, 130000, 0, "");
        Assertions.assertEquals(409, r.getResponse().getStatus());
        Assertions.assertTrue(r.getResponse().getContentAsString().contains("OVERPAYMENT"));
        Assertions.assertTrue(r.getResponse().getContentAsString().contains("30000"), "the message names the excess");
        Assertions.assertEquals(0, trustBalance(s[1]));
    }
    @Test
    void theExcessGoesToTrustAndTheInvoiceIsPaid() throws Exception {
        String[] s = issued();
        MvcResult r = pay(s, 130000, 0, ",'excessToTrust':true");
        Assertions.assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        Assertions.assertEquals(100000, ((Number) com.jayway.jsonpath.JsonPath.read(r.getResponse().getContentAsString(), "$.data.summary.paidAmount")).longValue());
        Assertions.assertEquals(0, ((Number) com.jayway.jsonpath.JsonPath.read(r.getResponse().getContentAsString(), "$.data.summary.balance")).longValue());
        Assertions.assertEquals(30000, ((Number) com.jayway.jsonpath.JsonPath.read(r.getResponse().getContentAsString(), "$.data.payments[0].excessToTrust")).longValue());
        Assertions.assertEquals(30000, trustBalance(s[1]));
    }
    @Test
    void taxWithheldAloneCanNeverBeKeptInTrust() throws Exception {
        String[] s = issued();
        MvcResult r = pay(s, 0, 120000, ",'excessToTrust':true");
        Assertions.assertEquals(409, r.getResponse().getStatus());
        Assertions.assertEquals(0, trustBalance(s[1]));
    }

    @Test
    void aRetryDoesNotDepositTheExcessTwice() throws Exception {
        String[] s = issued();
        String key = UUID.randomUUID().toString();
        String body = "{'amount':125000,'withheldAmount':0,'method':'CASH','paidOn':'%s','idempotencyKey':'%s','excessToTrust':true}".formatted(LocalDate.now(), key);
        Assertions.assertEquals(200, post(s[0], "/api/v1/billing/invoices/" + s[1] + "/payments", body).getResponse().getStatus());
        MvcResult again = post(s[0], "/api/v1/billing/invoices/" + s[1] + "/payments", body);
        Assertions.assertTrue(again.getResponse().getStatus() == 200 || again.getResponse().getStatus() == 409);
        Assertions.assertEquals(25000, trustBalance(s[1]));
    }
    @Test
    void aPaymentWithMoneyInTrustCannotBeReversedUntilTheDepositIs() throws Exception {
        String[] s = issued();
        MvcResult r = pay(s, 110000, 0, ",'excessToTrust':true");
        String payment = com.jayway.jsonpath.JsonPath.read(r.getResponse().getContentAsString(), "$.data.payments[0].id");
        MvcResult asked = post(s[0], "/api/v1/billing/invoices/" + s[1] + "/payments/" + payment + "/reverse", "{'reason':'Wrong client'}");
        String approval = read(asked, "$.data.approval.id");
        MvcResult done = post(token(user("ADMINISTRATOR")), "/api/v1/approvals/" + approval + "/approve", "{}");
        Assertions.assertTrue(done.getResponse().getContentAsString().contains("EXCESS_IN_TRUST") || done.getResponse().getStatus() >= 400, done.getResponse().getContentAsString());
        Assertions.assertEquals(10000, trustBalance(s[1]));
    }
}
