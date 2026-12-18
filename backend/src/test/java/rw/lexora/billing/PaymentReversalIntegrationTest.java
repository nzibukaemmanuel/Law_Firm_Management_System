package rw.lexora.billing;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import rw.lexora.support.ApiTestBase;

/** A payment keyed in by mistake is reversed, never edited: it stops counting, with who, when and why on record. */
class PaymentReversalIntegrationTest extends ApiTestBase {
    private String name() { return "Rv" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private MvcResult post(String token, String path, String body) throws Exception {
        return mvc.perform(as(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path), token)
                .contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn();
    }

    private record Scene(String lawyer, String acc, String portal, String invoice) {}

    /** An issued invoice of 100,000 for a new client who has a portal login. */
    private Scene scene() throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String c = createClient(lawyer, name(), "Rev");
        String matter = createMatter(lawyer, c, "Reversal matter");
        String inv = read(post(acc, "/api/v1/billing/invoices", "{'matterId':'%s','items':[{'description':'Fee','quantity':1,'unitAmount':100000}]}".formatted(matter)), "$.data.summary.id");
        post(acc, "/api/v1/billing/invoices/" + inv + "/issue", "{}");
        MvcResult r = post(lawyer, "/api/v1/clients/" + c + "/portal-users", "{'email':'c-%s@client.rw','fullName':'Portal Person'}".formatted(UUID.randomUUID()));
        UUID uid = UUID.fromString(read(r, "$.data.userId"));
        jdbc.update("update users set status = 'ACTIVE', password_hash = ? where id = ?", encoder.encode(PW), uid);
        return new Scene(lawyer, acc, token(users.findById(uid).orElseThrow()), inv);
    }

    /** Records a payment and returns its id. */
    private String pay(Scene s, long amount) throws Exception {
        MvcResult r = post(s.acc(), "/api/v1/billing/invoices/" + s.invoice() + "/payments",
                "{'amount':%d,'method':'BANK_TRANSFER','reference':'BK-%s','paidOn':'%s','idempotencyKey':'%s'}".formatted(amount, UUID.randomUUID(), LocalDate.now(), UUID.randomUUID()));
        Assertions.assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        java.util.List<String> ids = com.jayway.jsonpath.JsonPath.read(r.getResponse().getContentAsString(), "$.data.payments[*].id");
        return ids.get(ids.size() - 1);
    }

    private MvcResult reverse(String token, Scene s, String payment, String reason) throws Exception {
        return post(token, "/api/v1/billing/invoices/" + s.invoice() + "/payments/" + payment + "/reverse", "{'reason':'%s'}".formatted(reason));
    }

    private void approve(MvcResult pending) throws Exception {
        MvcResult a = post(token(user("ADMINISTRATOR")), "/api/v1/approvals/" + read(pending, "$.data.approval.id") + "/approve", "{}");
        Assertions.assertEquals(200, a.getResponse().getStatus(), a.getResponse().getContentAsString());
    }
    @Test
    void aReversedPaymentStopsCountingAndTheBalanceComesBack() throws Exception {
        Scene s = scene();
        String keep = pay(s, 20000);
        String wrong = pay(s, 30000);
        MvcResult asked = reverse(s.acc(), s, wrong, "Typed the wrong amount");
        Assertions.assertEquals(202, asked.getResponse().getStatus()); // a second person approves
        mvc.perform(as(get("/api/v1/billing/invoices/" + s.invoice()), s.acc())).andExpect(jsonPath("$.data.summary.paidAmount").value(50000));
        approve(asked);
        mvc.perform(as(get("/api/v1/billing/invoices/" + s.invoice()), s.acc())).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.summary.paidAmount").value(20000)).andExpect(jsonPath("$.data.summary.balance").value(80000))
                .andExpect(jsonPath("$.data.summary.status").value("PARTIALLY_PAID"))
                .andExpect(jsonPath("$.data.payments.length()").value(2))
                .andExpect(jsonPath("$.data.payments[1].reversed").value(true)).andExpect(jsonPath("$.data.payments[1].reversalReason").value("Typed the wrong amount"))
                .andExpect(jsonPath("$.data.payments[0].reversed").value(false));
        Assertions.assertNotNull(keep);
    }
    @Test
    void aFullyPaidInvoiceBecomesOpenAgainAndTheClientIsToldWhatWasCorrected() throws Exception {
        Scene s = scene();
        String wrong = pay(s, 100000);
        mvc.perform(as(get("/api/v1/billing/invoices/" + s.invoice()), s.acc())).andExpect(jsonPath("$.data.summary.status").value("PAID"));
        approve(reverse(s.acc(), s, wrong, "The money never arrived"));
        mvc.perform(as(get("/api/v1/billing/invoices/" + s.invoice()), s.acc())).andExpect(jsonPath("$.data.summary.status").value("ISSUED"))
                .andExpect(jsonPath("$.data.summary.balance").value(100000));
        // the client sees the invoice owing again, no payments listed, and a notice
        mvc.perform(as(get("/api/v1/portal/invoices"), s.portal())).andExpect(jsonPath("$.data[0].balance").value(100000))
                .andExpect(jsonPath("$.data[0].payments.length()").value(0));
        mvc.perform(as(get("/api/v1/portal/home"), s.portal())).andExpect(jsonPath("$.data.balanceDue").value(100000)).andExpect(jsonPath("$.data.paidTotal").value(0));
        mvc.perform(as(get("/api/v1/notifications"), s.portal())).andExpect(jsonPath("$.data.items[0].kind").value("PAYMENT_REVERSED"));
    }
    @Test
    void aPaymentCannotBeReversedTwiceOrByAnyone() throws Exception {
        Scene s = scene();
        String p = pay(s, 10000);
        Assertions.assertEquals(403, reverse(s.lawyer(), s, p, "Not allowed").getResponse().getStatus());
        Assertions.assertEquals(400, reverse(s.acc(), s, p, "").getResponse().getStatus()); // a reason is required
        approve(reverse(s.acc(), s, p, "Wrong invoice"));
        MvcResult again = reverse(s.acc(), s, p, "Again");
        // a second request is either refused now or fails on approval; either way nothing more is reversed
        if (again.getResponse().getStatus() == 202) {
            MvcResult a = post(token(user("ADMINISTRATOR")), "/api/v1/approvals/" + read(again, "$.data.approval.id") + "/approve", "{}");
            Assertions.assertNotEquals(200, a.getResponse().getStatus());
        }
        Assertions.assertEquals(1, jdbc.queryForObject("select count(*) from payment_reversals where payment_id = ?::uuid", Integer.class, p));
        mvc.perform(as(get("/api/v1/billing/invoices/" + s.invoice()), s.acc())).andExpect(jsonPath("$.data.summary.paidAmount").value(0));
    }
    @Test
    void reversedMoneyIsLeftOutOfTheDashboardAndTheStatement() throws Exception {
        Scene s = scene();
        long before = ((Number) com.jayway.jsonpath.JsonPath.read(mvc.perform(as(get("/api/v1/billing/summary"), s.acc())).andReturn().getResponse().getContentAsString(), "$.data.collectedThisMonth")).longValue();
        String p = pay(s, 40000);
        approve(reverse(s.acc(), s, p, "Entered twice"));
        long after = ((Number) com.jayway.jsonpath.JsonPath.read(mvc.perform(as(get("/api/v1/billing/summary"), s.acc())).andReturn().getResponse().getContentAsString(), "$.data.collectedThisMonth")).longValue();
        Assertions.assertEquals(before, after);
    }
    @Test
    void aPaymentWhoseMoneyWasPartlyRefundedCannotBeReversed() throws Exception {
        Scene s = scene();
        String p = pay(s, 100000);
        approve(post(s.acc(), "/api/v1/billing/invoices/" + s.invoice() + "/credit-notes", "{'amount':20000,'reason':'Fee reduced'}"));
        approve(post(s.acc(), "/api/v1/billing/invoices/" + s.invoice() + "/refunds",
                "{'amount':20000,'method':'BANK_TRANSFER','refundedOn':'%s','reason':'Overpaid','idempotencyKey':'%s'}".formatted(LocalDate.now(), UUID.randomUUID())));
        MvcResult asked = reverse(s.acc(), s, p, "Entered by mistake");
        Assertions.assertEquals(202, asked.getResponse().getStatus());
        MvcResult a = post(token(user("ADMINISTRATOR")), "/api/v1/approvals/" + read(asked, "$.data.approval.id") + "/approve", "{}");
        Assertions.assertEquals(409, a.getResponse().getStatus(), a.getResponse().getContentAsString());
        Assertions.assertEquals(0, jdbc.queryForObject("select count(*) from payment_reversals where payment_id = ?::uuid", Integer.class, p));
    }
}
