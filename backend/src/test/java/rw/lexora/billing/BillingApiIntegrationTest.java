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

class BillingApiIntegrationTest extends ApiTestBase {
    private String name() { return "Bil" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private MvcResult post(String token, String path, String body) throws Exception {
        return mvc.perform(as(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path), token)
                .contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn();
    }

    private String logTime(String lawyer, String matter, String hours, int rate) throws Exception {
        MvcResult r = post(lawyer, "/api/v1/billing/time-entries", "{'matterId':'%s','workDate':'%s','hours':%s,'hourlyRate':%d,'billable':true,'description':'Drafting'}"
                .formatted(matter, LocalDate.now(), hours, rate));
        Assertions.assertEquals(201, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        return read(r, "$.data.id");
    }

    /** Lawyer matter + accountant-issued invoice of 100,000 + 18% tax = 118,000. */
    private record Setup(String lawyer, String accountant, String matter, String invoice) {}

    private Setup issued() throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String matter = createMatter(lawyer, createClient(lawyer, name(), "Bill"), "Billing matter");
        String time = logTime(lawyer, matter, "2.0", 40000); // 80,000
        MvcResult exp = post(acc, "/api/v1/billing/expenses", "{'matterId':'%s','incurredOn':'%s','amount':20000,'description':'Court fees','billable':true}"
                .formatted(matter, LocalDate.now()));
        String expense = read(exp, "$.data.id");
        MvcResult inv = post(acc, "/api/v1/billing/invoices", "{'matterId':'%s','taxRate':18,'timeEntryIds':['%s'],'expenseIds':['%s']}"
                .formatted(matter, time, expense));
        Assertions.assertEquals(201, inv.getResponse().getStatus(), inv.getResponse().getContentAsString());
        String id = read(inv, "$.data.summary.id");
        mvc.perform(as(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                "/api/v1/billing/invoices/" + id + "/issue"), acc)).andExpect(status().isOk());
        return new Setup(lawyer, acc, matter, id);
    }

    private MvcResult pay(String token, String invoice, long amount, String key) throws Exception {
        return post(token, "/api/v1/billing/invoices/" + invoice + "/payments",
                "{'amount':%d,'method':'MOBILE_MONEY','reference':'MM1','paidOn':'%s','idempotencyKey':'%s'}"
                        .formatted(amount, LocalDate.now(), key));
    }

    private MvcResult payWithheld(String token, String invoice, long cash, long withheld, String certificate, String key) throws Exception {
        return post(token, "/api/v1/billing/invoices/" + invoice + "/payments",
                "{'amount':%d,'withheldAmount':%d,'whtCertificate':%s,'method':'BANK_TRANSFER','paidOn':'%s','idempotencyKey':'%s'}"
                        .formatted(cash, withheld, certificate == null ? "null" : "'" + certificate + "'", LocalDate.now(), key));
    }

    private MvcResult refund(String token, String invoice, long amount, String key) throws Exception {
        return post(token, "/api/v1/billing/invoices/" + invoice + "/refunds",
                "{'amount':%d,'method':'BANK_TRANSFER','refundedOn':'%s','reason':'Credit note after payment','idempotencyKey':'%s'}"
                        .formatted(amount, LocalDate.now(), key));
    }

    @Test
    void withholdingTaxCreditNotesAndRefundsKeepTheBalanceHonest() throws Exception {
        Setup s = issued(); // 118,000
        Assertions.assertEquals(400, payWithheld(s.accountant, s.invoice, 50000, 10000, null, "wht-nocert-01").getResponse().getStatus());
        MvcResult first = payWithheld(s.accountant, s.invoice, 50000, 10000, "RRA-2026-001", "wht-key-00001");
        Assertions.assertEquals(200, first.getResponse().getStatus(), first.getResponse().getContentAsString());
        Assertions.assertEquals("PARTIALLY_PAID", read(first, "$.data.summary.status"));
        Assertions.assertEquals(58000, (int) com.jayway.jsonpath.JsonPath.read(first.getResponse().getContentAsString(), "$.data.summary.balance"));

        Assertions.assertEquals(403, post(s.lawyer, "/api/v1/billing/invoices/" + s.invoice + "/credit-notes", "{'amount':1000,'reason':'x'}").getResponse().getStatus());
        Assertions.assertEquals("CREDIT_TOO_LARGE", read(post(s.accountant, "/api/v1/billing/invoices/" + s.invoice + "/credit-notes",
                "{'amount':200000,'reason':'Too much'}"), "$.error.code"));
        MvcResult credit = post(s.accountant, "/api/v1/billing/invoices/" + s.invoice + "/credit-notes", "{'amount':18000,'reason':'Fee agreed down'}");
        Assertions.assertEquals(200, credit.getResponse().getStatus(), credit.getResponse().getContentAsString());
        Assertions.assertEquals(40000, (int) com.jayway.jsonpath.JsonPath.read(credit.getResponse().getContentAsString(), "$.data.summary.balance"));
        Assertions.assertTrue(((String) read(credit, "$.data.creditNotes[0].creditNumber")).matches("CN-\\d{4}-\\d{4,}"));

        Assertions.assertEquals("PAID", read(pay(s.accountant, s.invoice, 40000, "wht-key-00002"), "$.data.summary.status"));
        Assertions.assertEquals(403, refund(s.lawyer, s.invoice, 1000, "ref-lawyer-01").getResponse().getStatus());
        Assertions.assertEquals("REFUND_TOO_LARGE", read(refund(s.accountant, s.invoice, 1000, "ref-key-00000"), "$.error.code"));

        post(s.accountant, "/api/v1/billing/invoices/" + s.invoice + "/credit-notes", "{'amount':5000,'reason':'Further reduction'}");
        Assertions.assertEquals("REFUND_TOO_LARGE", read(refund(s.accountant, s.invoice, 6000, "ref-key-00001"), "$.error.code"));
        MvcResult ok = refund(s.accountant, s.invoice, 5000, "ref-key-00002");
        Assertions.assertEquals(200, ok.getResponse().getStatus(), ok.getResponse().getContentAsString());
        Assertions.assertEquals(5000, (int) com.jayway.jsonpath.JsonPath.read(ok.getResponse().getContentAsString(), "$.data.refundedAmount"));
        Assertions.assertEquals(0, (int) com.jayway.jsonpath.JsonPath.read(ok.getResponse().getContentAsString(), "$.data.refundableAmount"));
        MvcResult retry = refund(s.accountant, s.invoice, 5000, "ref-key-00002"); // safe retry: no second refund
        Assertions.assertEquals(5000, (int) com.jayway.jsonpath.JsonPath.read(retry.getResponse().getContentAsString(), "$.data.refundedAmount"));
        Assertions.assertEquals("INVALID_TRANSITION", read(post(s.accountant, "/api/v1/billing/invoices/" + s.invoice + "/void", "{'reason':'Oops'}"), "$.error.code"));
    }

    @Test
    void anInvoiceCreditedInFullIsCredited() throws Exception {
        Setup s = issued();
        MvcResult r = post(s.accountant, "/api/v1/billing/invoices/" + s.invoice + "/credit-notes", "{'amount':118000,'reason':'Cancelled engagement'}");
        Assertions.assertEquals("CREDITED", read(r, "$.data.summary.status"));
        Assertions.assertEquals(0, (int) com.jayway.jsonpath.JsonPath.read(r.getResponse().getContentAsString(), "$.data.summary.balance"));
    }

    @Test
    void invoiceTotalsTaxAndNumberingAreComputedByTheServer() throws Exception {
        Setup s = issued();
        mvc.perform(as(get("/api/v1/billing/invoices/" + s.invoice), s.accountant)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.subtotal").value(100000)).andExpect(jsonPath("$.data.taxAmount").value(18000))
                .andExpect(jsonPath("$.data.summary.total").value(118000)).andExpect(jsonPath("$.data.summary.status").value("ISSUED"))
                .andExpect(jsonPath("$.data.summary.invoiceNumber").value(org.hamcrest.Matchers.matchesPattern("LEX-\\d{4}-\\d{4,}")))
                .andExpect(jsonPath("$.data.items.length()").value(2));
    }

    @Test
    void entriesCannotBeBilledTwice() throws Exception {
        Setup s = issued();
        String time = logTime(s.lawyer, s.matter, "1.0", 10000);
        post(s.accountant, "/api/v1/billing/invoices", "{'matterId':'%s','timeEntryIds':['%s']}".formatted(s.matter, time));
        MvcResult again = post(s.accountant, "/api/v1/billing/invoices", "{'matterId':'%s','timeEntryIds':['%s']}".formatted(s.matter, time));
        Assertions.assertEquals("ENTRY_NOT_BILLABLE", read(again, "$.error.code"));
    }

    @Test
    void paymentsArePartialIdempotentAndNeverExceedTheBalance() throws Exception {
        Setup s = issued();
        MvcResult first = pay(s.accountant, s.invoice, 50000, "key-first-0001");
        Assertions.assertEquals(200, first.getResponse().getStatus());
        Assertions.assertEquals("PARTIALLY_PAID", read(first, "$.data.summary.status"));
        // retry with the same key: no second payment
        MvcResult retry = pay(s.accountant, s.invoice, 50000, "key-first-0001");
        Assertions.assertEquals(1, (int) read(retry, "$.data.payments.length()"));
        Assertions.assertEquals(68000, (int) read(retry, "$.data.summary.balance"));
        // same key, different amount: rejected
        Assertions.assertEquals("IDEMPOTENCY_KEY_REUSED", read(pay(s.accountant, s.invoice, 1000, "key-first-0001"), "$.error.code"));
        // overpayment
        Assertions.assertEquals("OVERPAYMENT", read(pay(s.accountant, s.invoice, 68001, "key-over-0002"), "$.error.code"));
        MvcResult last = pay(s.accountant, s.invoice, 68000, "key-last-0003");
        Assertions.assertEquals("PAID", read(last, "$.data.summary.status"));
        Assertions.assertEquals(409, pay(s.accountant, s.invoice, 1, "key-late-0004").getResponse().getStatus());
    }

    @Test
    void paymentsAreAppendOnlyInTheDatabase() throws Exception {
        Setup s = issued();
        pay(s.accountant, s.invoice, 1000, "key-immut-0001");
        Assertions.assertThrows(Exception.class, () -> jdbc.update("update payments set amount = 1 where invoice_id = ?::uuid", s.invoice));
        Assertions.assertThrows(Exception.class, () -> jdbc.update("delete from payments where invoice_id = ?::uuid", s.invoice));
    }

    @Test
    void voidReleasesEntriesButNotWhenPaid() throws Exception {
        Setup s = issued();
        pay(s.accountant, s.invoice, 1000, "key-void-0001");
        Assertions.assertEquals(409, post(s.accountant, "/api/v1/billing/invoices/" + s.invoice + "/void", "{'reason':'Mistake'}").getResponse().getStatus());

        String time = logTime(s.lawyer, s.matter, "1.0", 5000);
        String inv = read(post(s.accountant, "/api/v1/billing/invoices", "{'matterId':'%s','timeEntryIds':['%s']}".formatted(s.matter, time)), "$.data.summary.id");
        mvc.perform(as(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                "/api/v1/billing/invoices/" + inv + "/void"), s.accountant).contentType(MediaType.APPLICATION_JSON)
                .content("{}")).andExpect(status().isBadRequest());
        post(s.accountant, "/api/v1/billing/invoices/" + inv + "/void", "{'reason':'Wrong matter'}");
        mvc.perform(as(get("/api/v1/billing/time-entries?unbilled=true&matterId=" + s.matter), s.lawyer))
                .andExpect(jsonPath("$.data[?(@.id=='" + time + "')]").exists());
    }

    @Test
    void visibilityFollowsMatterAccessAndRoles() throws Exception {
        Setup s = issued();
        String outsider = token(user("LAWYER"));
        mvc.perform(as(get("/api/v1/billing/invoices/" + s.invoice), outsider)).andExpect(status().isNotFound());
        mvc.perform(as(get("/api/v1/billing/invoices/" + s.invoice), s.lawyer)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.canRecordPayment").value(false));
        mvc.perform(as(get("/api/v1/billing/invoices"), outsider)).andExpect(jsonPath("$.data.length()").value(0));
        // a lawyer cannot bill, pay or log time on a matter they are not on
        Assertions.assertEquals(403, post(s.lawyer, "/api/v1/billing/invoices", "{'matterId':'%s','items':[{'description':'x','quantity':1,'unitAmount':1}]}".formatted(s.matter)).getResponse().getStatus());
        Assertions.assertEquals(403, pay(s.lawyer, s.invoice, 1, "key-lawyer-0001").getResponse().getStatus());
        Assertions.assertEquals(404, post(outsider, "/api/v1/billing/time-entries", "{'matterId':'%s','workDate':'%s','hours':1,'hourlyRate':1,'billable':true,'description':'x'}".formatted(s.matter, LocalDate.now())).getResponse().getStatus());
        // receptionist has no billing access at all
        String rec = token(user("RECEPTIONIST"));
        mvc.perform(as(get("/api/v1/billing/invoices"), rec)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/billing/invoices")).andExpect(status().isUnauthorized());
    }

    @Test
    void draftsAreHiddenFromLawyersAndSummaryIsForFinanceRoles() throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String matter = createMatter(lawyer, createClient(lawyer, name(), "Draft"), "Draft matter");
        String id = read(post(acc, "/api/v1/billing/invoices", "{'matterId':'%s','items':[{'description':'Fee','quantity':1,'unitAmount':5000}]}".formatted(matter)), "$.data.summary.id");
        mvc.perform(as(get("/api/v1/billing/invoices/" + id), lawyer)).andExpect(status().isNotFound());
        mvc.perform(as(get("/api/v1/billing/invoices/" + id), acc)).andExpect(jsonPath("$.data.canIssue").value(true));
        mvc.perform(as(get("/api/v1/billing/summary"), acc)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.draftCount").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1)));
        mvc.perform(as(get("/api/v1/billing/summary"), lawyer)).andExpect(status().isForbidden());
        Assertions.assertEquals(200, post(acc, "/api/v1/billing/invoices/" + id + "/void", "{'reason':'Not needed'}").getResponse().getStatus());
    }
}
