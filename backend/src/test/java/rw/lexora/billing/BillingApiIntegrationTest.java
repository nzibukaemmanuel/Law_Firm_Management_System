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

    @Test
    void anInvoiceBelongsToTheClientAndNeedsNoMatter() throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String client = createClient(lawyer, name(), "Cli");
        MvcResult inv = post(acc, "/api/v1/billing/invoices",
                "{'clientId':'%s','taxRate':0,'items':[{'description':'Initial fee','quantity':1,'unitAmount':300000}]}".formatted(client));
        Assertions.assertEquals(201, inv.getResponse().getStatus(), inv.getResponse().getContentAsString());
        String id = read(inv, "$.data.summary.id");
        Assertions.assertEquals(client, read(inv, "$.data.summary.clientId"));
        mvc.perform(as(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/billing/invoices/" + id + "/issue"), acc))
                .andExpect(status().isOk());
        // the client paid an initial part
        Assertions.assertEquals(200, pay(acc, id, 100000, "k-" + id).getResponse().getStatus());
        mvc.perform(as(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/billing/invoices/" + id), acc))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.summary.status").value("PARTIALLY_PAID"))
                .andExpect(jsonPath("$.data.summary.balance").value(200000))
                .andExpect(jsonPath("$.data.summary.matterId").doesNotExist());
        mvc.perform(as(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/billing/invoices/page?size=50"), acc))
                .andExpect(status().isOk());
        mvc.perform(as(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/billing/invoices/" + id + "/pdf"), acc))
                .andExpect(status().isOk());
        // asking for nothing at all, or for a matter that belongs to someone else, is refused
        MvcResult none = post(acc, "/api/v1/billing/invoices", "{'items':[{'description':'x','quantity':1,'unitAmount':1}]}");
        Assertions.assertEquals(400, none.getResponse().getStatus());
        String other = createMatter(lawyer, createClient(lawyer, name(), "Oth"), "Matter of another client");
        MvcResult mismatch = post(acc, "/api/v1/billing/invoices",
                "{'clientId':'%s','matterId':'%s','items':[{'description':'x','quantity':1,'unitAmount':1}]}".formatted(client, other));
        Assertions.assertEquals(400, mismatch.getResponse().getStatus());
    }

    private MvcResult put(String token, String path, String body) throws Exception {
        return mvc.perform(as(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(path), token)
                .contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn();
    }

    @Test
    void aDraftCanBeEditedButAnIssuedInvoiceCannot() throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String client = createClient(lawyer, name(), "Edt");
        MvcResult inv = post(acc, "/api/v1/billing/invoices",
                "{'clientId':'%s','taxRate':0,'items':[{'description':'Fee','quantity':1,'unitAmount':100000}]}".formatted(client));
        String id = read(inv, "$.data.summary.id");
        // change the rate, the amount and add a second line
        MvcResult edited = put(acc, "/api/v1/billing/invoices/" + id,
                "{'clientId':'%s','taxRate':18,'dueDate':'%s','items':[{'description':'Fee','quantity':1,'unitAmount':200000},{'description':'Filing','quantity':2,'unitAmount':50000}]}"
                        .formatted(client, LocalDate.now().plusDays(30)));
        Assertions.assertEquals(200, edited.getResponse().getStatus(), edited.getResponse().getContentAsString());
        Assertions.assertEquals(300000, ((Number) com.jayway.jsonpath.JsonPath.read(edited.getResponse().getContentAsString(), "$.data.subtotal")).intValue());
        Assertions.assertEquals(54000, ((Number) com.jayway.jsonpath.JsonPath.read(edited.getResponse().getContentAsString(), "$.data.taxAmount")).intValue());
        Assertions.assertEquals(2, ((java.util.List<?>) com.jayway.jsonpath.JsonPath.read(edited.getResponse().getContentAsString(), "$.data.items")).size());
        // moving it to another client is fine while nothing is billed on it
        String other = createClient(lawyer, name(), "Oth");
        Assertions.assertEquals(200, put(acc, "/api/v1/billing/invoices/" + id,
                "{'clientId':'%s','taxRate':18,'items':[{'description':'Fee','quantity':1,'unitAmount':200000}]}".formatted(other)).getResponse().getStatus());
        // an invoice with no lines is refused
        Assertions.assertEquals(400, put(acc, "/api/v1/billing/invoices/" + id, "{'clientId':'%s','taxRate':0}".formatted(other)).getResponse().getStatus());
        // once issued it is a legal document: no more edits
        mvc.perform(as(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/billing/invoices/" + id + "/issue"), acc))
                .andExpect(status().isOk());
        Assertions.assertEquals(409, put(acc, "/api/v1/billing/invoices/" + id,
                "{'clientId':'%s','items':[{'description':'Fee','quantity':1,'unitAmount':1}]}".formatted(other)).getResponse().getStatus());
        // and a lawyer may not edit invoices at all
        Assertions.assertEquals(403, put(lawyer, "/api/v1/billing/invoices/" + id, "{'clientId':'%s'}".formatted(other)).getResponse().getStatus());
    }

    @Test
    void editingADraftKeepsItsBilledTimeAndLocksTheClient() throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String client = createClient(lawyer, name(), "Lck");
        String matter = createMatter(lawyer, client, "Locked matter");
        String time = logTime(lawyer, matter, "2.0", 40000); // 80,000
        MvcResult inv = post(acc, "/api/v1/billing/invoices", "{'matterId':'%s','taxRate':0,'timeEntryIds':['%s']}".formatted(matter, time));
        String id = read(inv, "$.data.summary.id");
        Assertions.assertEquals(1, ((Number) com.jayway.jsonpath.JsonPath.read(inv.getResponse().getContentAsString(), "$.data.entryLineCount")).intValue());
        MvcResult edited = put(acc, "/api/v1/billing/invoices/" + id,
                "{'matterId':'%s','taxRate':18,'items':[{'description':'Extra','quantity':1,'unitAmount':20000}]}".formatted(matter));
        Assertions.assertEquals(200, edited.getResponse().getStatus(), edited.getResponse().getContentAsString());
        String body = edited.getResponse().getContentAsString();
        Assertions.assertEquals(100000, ((Number) com.jayway.jsonpath.JsonPath.read(body, "$.data.subtotal")).intValue());
        Assertions.assertEquals(18000, ((Number) com.jayway.jsonpath.JsonPath.read(body, "$.data.taxAmount")).intValue());
        Assertions.assertEquals(2, ((java.util.List<?>) com.jayway.jsonpath.JsonPath.read(body, "$.data.items")).size());
        // the billed time is still on this invoice, so another invoice cannot take it
        MvcResult again = post(acc, "/api/v1/billing/invoices", "{'matterId':'%s','timeEntryIds':['%s']}".formatted(matter, time));
        Assertions.assertEquals(400, again.getResponse().getStatus());
        // the client cannot change while time is billed on it
        String other = createClient(lawyer, name(), "Oth");
        Assertions.assertEquals(409, put(acc, "/api/v1/billing/invoices/" + id,
                "{'clientId':'%s','taxRate':0,'items':[{'description':'x','quantity':1,'unitAmount':1}]}".formatted(other)).getResponse().getStatus());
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
                "{'amount':%d,'method':'MOBILE_MONEY','reference':'MM-%s','paidOn':'%s','idempotencyKey':'%s'}"
                        .formatted(amount, UUID.randomUUID(), LocalDate.now(), key));
    }

    private MvcResult payWithheld(String token, String invoice, long cash, long withheld, String certificate, String key) throws Exception {
        return post(token, "/api/v1/billing/invoices/" + invoice + "/payments",
                "{'amount':%d,'withheldAmount':%d,'whtCertificate':%s,'method':'BANK_TRANSFER','reference':'BT-%s','paidOn':'%s','idempotencyKey':'%s'}"
                        .formatted(cash, withheld, certificate == null ? "null" : "'" + certificate + "'", UUID.randomUUID(), LocalDate.now(), key));
    }

    /** Sends a sensitive request (it must wait for approval), has an administrator approve it, and returns the invoice. */
    private MvcResult approved(String requester, String invoice, String path, String body) throws Exception {
        MvcResult r = post(requester, "/api/v1/billing/invoices/" + invoice + path, body);
        Assertions.assertEquals(202, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        approve(read(r, "$.data.approval.id"));
        return mvc.perform(as(get("/api/v1/billing/invoices/" + invoice), requester)).andReturn();
    }

    /** A draft invoice of one fresh time entry on the matter. */
    private void draftInvoice(String lawyer, String accountant, String matter) throws Exception {
        String time = logTime(lawyer, matter, "1.0", 10000);
        MvcResult inv = post(accountant, "/api/v1/billing/invoices", "{'matterId':'%s','taxRate':0,'timeEntryIds':['%s']}".formatted(matter, time));
        Assertions.assertEquals(201, inv.getResponse().getStatus(), inv.getResponse().getContentAsString());
    }

    @Test
    void pagedInvoiceListCountsPagesSearchesAndFilters() throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String client = name();
        String matter = createMatter(lawyer, createClient(lawyer, client, "Paged"), "Paged billing");
        for (int i = 0; i < 3; i++) draftInvoice(lawyer, acc, matter);

        mvc.perform(as(get("/api/v1/billing/invoices/page?matterId=" + matter + "&size=2&page=0"), acc)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(3)).andExpect(jsonPath("$.data.totalPages").value(2))
                .andExpect(jsonPath("$.data.items.length()").value(2));
        mvc.perform(as(get("/api/v1/billing/invoices/page?matterId=" + matter + "&size=2&page=1"), acc))
                .andExpect(jsonPath("$.data.items.length()").value(1)).andExpect(jsonPath("$.data.page").value(1));
        // search by client name (any case), combined with a filter; no match gives an empty page
        mvc.perform(as(get("/api/v1/billing/invoices/page?q=" + client.toUpperCase()), acc))
                .andExpect(jsonPath("$.data.totalElements").value(3));
        mvc.perform(as(get("/api/v1/billing/invoices/page?status=draft&q=" + client + " paged"), acc))
                .andExpect(jsonPath("$.data.totalElements").value(3));
        mvc.perform(as(get("/api/v1/billing/invoices/page?status=VOID&q=" + client), acc))
                .andExpect(jsonPath("$.data.totalElements").value(0)).andExpect(jsonPath("$.data.items.length()").value(0));
        mvc.perform(as(get("/api/v1/billing/invoices/page?q=%"), acc)).andExpect(jsonPath("$.data.totalElements").value(0));
    }

    @Test
    void pagedInvoiceListKeepsVisibilityRulesAndRejectsBadPaging() throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String matter = createMatter(lawyer, createClient(lawyer, name(), "Vis"), "Visible billing");
        draftInvoice(lawyer, acc, matter);

        // the lawyer is on the matter but may not see drafts; a lawyer who is not on it sees nothing either way
        mvc.perform(as(get("/api/v1/billing/invoices/page?matterId=" + matter), lawyer)).andExpect(jsonPath("$.data.totalElements").value(0));
        mvc.perform(as(get("/api/v1/billing/invoices/page?matterId=" + matter), token(user("LAWYER"))))
                .andExpect(jsonPath("$.data.totalElements").value(0));
        mvc.perform(as(get("/api/v1/billing/invoices/page?matterId=" + matter), acc)).andExpect(jsonPath("$.data.totalElements").value(1));
        mvc.perform(as(get("/api/v1/billing/invoices/page?size=0"), acc)).andExpect(status().isBadRequest());
        mvc.perform(as(get("/api/v1/billing/invoices/page?size=101"), acc)).andExpect(status().isBadRequest());
        mvc.perform(as(get("/api/v1/billing/invoices/page?page=-1"), acc)).andExpect(status().isBadRequest());
    }

    private String admin;

    private void approve(String approvalId) throws Exception {
        if (admin == null) admin = token(user("ADMINISTRATOR"));
        MvcResult a = post(admin, "/api/v1/approvals/" + approvalId + "/approve", "{}");
        Assertions.assertEquals(200, a.getResponse().getStatus(), a.getResponse().getContentAsString());
    }

    private MvcResult refund(String token, String invoice, long amount, String key) throws Exception {
        return post(token, "/api/v1/billing/invoices/" + invoice + "/refunds",
                "{'amount':%d,'method':'BANK_TRANSFER','refundedOn':'%s','reason':'Credit note after payment','idempotencyKey':'%s'}"
                        .formatted(amount, UUID.randomUUID(), LocalDate.now(), key));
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
        MvcResult credit = approved(s.accountant, s.invoice, "/credit-notes", "{'amount':18000,'reason':'Fee agreed down'}");
        Assertions.assertEquals(200, credit.getResponse().getStatus(), credit.getResponse().getContentAsString());
        Assertions.assertEquals(40000, (int) com.jayway.jsonpath.JsonPath.read(credit.getResponse().getContentAsString(), "$.data.summary.balance"));
        Assertions.assertTrue(((String) read(credit, "$.data.creditNotes[0].creditNumber")).matches("CN-\\d{4}-\\d{4,}"));

        Assertions.assertEquals("PAID", read(pay(s.accountant, s.invoice, 40000, "wht-key-00002"), "$.data.summary.status"));
        Assertions.assertEquals(403, refund(s.lawyer, s.invoice, 1000, "ref-lawyer-01").getResponse().getStatus());
        Assertions.assertEquals("REFUND_TOO_LARGE", read(refund(s.accountant, s.invoice, 1000, "ref-key-00000"), "$.error.code"));

        approved(s.accountant, s.invoice, "/credit-notes", "{'amount':5000,'reason':'Further reduction'}");
        Assertions.assertEquals("REFUND_TOO_LARGE", read(refund(s.accountant, s.invoice, 6000, "ref-key-00001"), "$.error.code"));
        MvcResult first5 = refund(s.accountant, s.invoice, 5000, "ref-key-00002");
        Assertions.assertEquals(202, first5.getResponse().getStatus(), first5.getResponse().getContentAsString());
        Assertions.assertEquals("ALREADY_PENDING", read(refund(s.accountant, s.invoice, 5000, "ref-key-00003"), "$.error.code"));
        approve(read(first5, "$.data.approval.id"));
        MvcResult ok = mvc.perform(as(get("/api/v1/billing/invoices/" + s.invoice), s.accountant)).andReturn();
        Assertions.assertEquals(5000, (int) com.jayway.jsonpath.JsonPath.read(ok.getResponse().getContentAsString(), "$.data.refundedAmount"));
        Assertions.assertEquals(0, (int) com.jayway.jsonpath.JsonPath.read(ok.getResponse().getContentAsString(), "$.data.refundableAmount"));
        Assertions.assertEquals("REFUND_TOO_LARGE", read(refund(s.accountant, s.invoice, 5000, "ref-key-00002"), "$.error.code")); // nothing left to refund
        Assertions.assertEquals("INVALID_TRANSITION", read(post(s.accountant, "/api/v1/billing/invoices/" + s.invoice + "/void", "{'reason':'Oops'}"), "$.error.code"));
    }

    @Test
    void nobodyApprovesTheirOwnRequestAndRejectionNeedsAReason() throws Exception {
        Setup s = issued();
        String partner = token(user("MANAGING_PARTNER"));
        String adminA = token(user("ADMINISTRATOR"));
        // an administrator may both ask and decide, but never on the same request
        MvcResult own = post(adminA, "/api/v1/billing/invoices/" + s.invoice + "/credit-notes", "{'amount':1000,'reason':'Goodwill'}");
        Assertions.assertEquals(202, own.getResponse().getStatus());
        String id = read(own, "$.data.approval.id");
        Assertions.assertEquals("OWN_REQUEST", read(post(adminA, "/api/v1/approvals/" + id + "/approve", "{}"), "$.error.code"));
        Assertions.assertEquals(403, post(s.accountant, "/api/v1/approvals/" + id + "/approve", "{}").getResponse().getStatus());
        Assertions.assertEquals("NOTE_REQUIRED", read(post(partner, "/api/v1/approvals/" + id + "/reject", "{}"), "$.error.code"));
        Assertions.assertEquals("REJECTED", read(post(partner, "/api/v1/approvals/" + id + "/reject", "{'note':'Not agreed with the client'}"), "$.data.status"));
        Assertions.assertEquals("ALREADY_DECIDED", read(post(partner, "/api/v1/approvals/" + id + "/approve", "{}"), "$.error.code"));
        // nothing was credited
        mvc.perform(as(get("/api/v1/billing/invoices/" + s.invoice), s.accountant)).andExpect(jsonPath("$.data.creditedAmount").value(0))
                .andExpect(jsonPath("$.data.summary.balance").value(118000));
    }

    @Test
    void requestersSeeOnlyTheirOwnRequestsAndCanCancelThem() throws Exception {
        Setup s = issued();
        String other = token(user("ACCOUNTANT"));
        MvcResult r = post(s.accountant, "/api/v1/billing/invoices/" + s.invoice + "/void", "{'reason':'Raised in error'}");
        Assertions.assertEquals(202, r.getResponse().getStatus());
        String id = read(r, "$.data.approval.id");
        mvc.perform(as(get("/api/v1/approvals"), s.accountant)).andExpect(jsonPath("$.data[?(@.id=='" + id + "')]").exists());
        mvc.perform(as(get("/api/v1/approvals"), other)).andExpect(jsonPath("$.data[?(@.id=='" + id + "')]").doesNotExist());
        mvc.perform(as(get("/api/v1/approvals"), token(user("MANAGING_PARTNER")))).andExpect(jsonPath("$.data[?(@.id=='" + id + "')].canDecide").value(true));
        Assertions.assertEquals(404, post(other, "/api/v1/approvals/" + id + "/cancel", "{}").getResponse().getStatus());
        Assertions.assertEquals("CANCELLED", read(post(s.accountant, "/api/v1/approvals/" + id + "/cancel", "{}"), "$.data.status"));
        mvc.perform(as(get("/api/v1/billing/invoices/" + s.invoice), s.accountant)).andExpect(jsonPath("$.data.summary.status").value("ISSUED"));
    }

    @Test
    void anApprovedVoidReleasesTheBilledWork() throws Exception {
        Setup s = issued();
        MvcResult inv = approved(s.accountant, s.invoice, "/void", "{'reason':'Wrong client'}");
        Assertions.assertEquals("VOID", read(inv, "$.data.summary.status"));
        mvc.perform(as(get("/api/v1/billing/time-entries?unbilled=true&matterId=" + s.matter), s.lawyer))
                .andExpect(jsonPath("$.data.length()").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1)));
    }

    @Test
    void anInvoiceCreditedInFullIsCredited() throws Exception {
        Setup s = issued();
        MvcResult r = approved(s.accountant, s.invoice, "/credit-notes", "{'amount':118000,'reason':'Cancelled engagement'}");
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

    @Test
    void anIssuedInvoiceCanBeDownloadedAsAnAuditedPdfAndTheSummaryNamesTheClient() throws Exception {
        Setup s = issued();
        var res = mvc.perform(as(get("/api/v1/billing/invoices/" + s.invoice() + "/pdf"), s.accountant())).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PDF)).andReturn().getResponse().getContentAsByteArray();
        Assertions.assertEquals("%PDF", new String(res, 0, 4, java.nio.charset.StandardCharsets.US_ASCII));
        Assertions.assertEquals(1, jdbc.queryForObject("select count(*) from audit_log where action = 'INVOICE_DOWNLOADED' and entity_id = ?", Integer.class, s.invoice()));
        mvc.perform(as(get("/api/v1/billing/invoices/" + s.invoice()), s.accountant())).andExpect(jsonPath("$.data.summary.clientId").isNotEmpty());
        mvc.perform(as(get("/api/v1/billing/invoices/" + s.invoice() + "/pdf"), token(user("RECEPTIONIST")))).andExpect(status().isForbidden());
    }

    @Test
    void aDraftInvoiceHasNoPdf() throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String matter = createMatter(lawyer, createClient(lawyer, name(), "Bill"), "Draft matter");
        MvcResult inv = post(acc, "/api/v1/billing/invoices", "{'matterId':'%s','taxRate':0,'items':[{'description':'Fixed fee','quantity':1,'unitAmount':1000}]}".formatted(matter));
        Assertions.assertEquals(201, inv.getResponse().getStatus(), inv.getResponse().getContentAsString());
        mvc.perform(as(get("/api/v1/billing/invoices/" + read(inv, "$.data.summary.id") + "/pdf"), acc)).andExpect(status().isConflict());
    }
}
