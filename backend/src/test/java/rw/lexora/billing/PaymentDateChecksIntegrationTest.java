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

/** Hand-typed payment and refund dates are checked, so the money that is counted has really arrived. */
class PaymentDateChecksIntegrationTest extends ApiTestBase {
    private String name() { return "Dt" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private MvcResult post(String token, String path, String body) throws Exception {
        return mvc.perform(as(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path), token)
                .contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn();
    }

    /** An issued invoice of 100,000 for a new client; returns {accountant token, invoice id}. */
    private String[] issued() throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String matter = createMatter(lawyer, createClient(lawyer, name(), "Date"), "Date matter");
        MvcResult inv = post(acc, "/api/v1/billing/invoices", "{'matterId':'%s','items':[{'description':'Fee','quantity':1,'unitAmount':100000}]}".formatted(matter));
        String id = read(inv, "$.data.summary.id");
        post(acc, "/api/v1/billing/invoices/" + id + "/issue", "{}");
        return new String[] {acc, id};
    }

    private MvcResult pay(String[] s, LocalDate on, String key) throws Exception {
        return post(s[0], "/api/v1/billing/invoices/" + s[1] + "/payments",
                "{'amount':10000,'method':'MOBILE_MONEY','reference':'R-%s','paidOn':'%s','idempotencyKey':'%s'}".formatted(key, on, key));
    }

    @Test
    void aPaymentDatedTomorrowIsRefused() throws Exception {
        String[] s = issued();
        MvcResult r = pay(s, LocalDate.now().plusDays(2), "future-001");
        Assertions.assertEquals(400, r.getResponse().getStatus());
        Assertions.assertEquals("INVALID_DATE", read(r, "$.error.code"));
        Assertions.assertEquals(200, pay(s, LocalDate.now(), "today-0001").getResponse().getStatus());
    }

    @Test
    void aPaymentBeforeTheInvoiceExistedIsRefused() throws Exception {
        String[] s = issued();
        MvcResult r = pay(s, LocalDate.now().minusDays(3), "early-0001");
        Assertions.assertEquals(400, r.getResponse().getStatus());
        Assertions.assertEquals("PAID_BEFORE_ISSUE", read(r, "$.error.code"));
        Assertions.assertEquals(0, jdbc.queryForObject("select count(*) from payments where invoice_id = ?::uuid", Integer.class, s[1]));
    }

    @Test
    void aRefundDatedInTheFutureIsRefused() throws Exception {
        String[] s = issued();
        Assertions.assertEquals(200, pay(s, LocalDate.now(), "refpay-001").getResponse().getStatus());
        MvcResult r = post(s[0], "/api/v1/billing/invoices/" + s[1] + "/refunds",
                "{'amount':1000,'method':'BANK_TRANSFER','refundedOn':'%s','reason':'Typo','idempotencyKey':'refund-0001'}".formatted(LocalDate.now().plusDays(5)));
        Assertions.assertEquals(400, r.getResponse().getStatus());
        Assertions.assertEquals("INVALID_DATE", read(r, "$.error.code"));
    }
}
