package rw.lexora.trust;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import rw.lexora.support.ApiTestBase;

class TrustApiIntegrationTest extends ApiTestBase {
    private String accountant;
    private String admin;
    private String lawyer;

    private void people() throws Exception {
        if (accountant != null) return;
        accountant = token(user("ACCOUNTANT"));
        admin = token(user("ADMINISTRATOR"));
        lawyer = token(user("LAWYER"));
    }

    private MvcResult post(String token, String path, String body) throws Exception {
        return mvc.perform(as(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path), token)
                .contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn();
    }

    private String newClient() throws Exception {
        return createClient(lawyer, "Trust" + UUID.randomUUID().toString().replace("-", "").substring(0, 10), "Client");
    }

    private String key() { return UUID.randomUUID().toString(); }

    private MvcResult deposit(String client, long amount) throws Exception {
        return post(accountant, "/api/v1/trust/deposits", "{'clientId':'%s','amount':%d,'method':'BANK_TRANSFER','entryDate':'%s','description':'Advance','idempotencyKey':'%s'}"
                .formatted(client, amount, LocalDate.now(), key()));
    }

    private MvcResult withdraw(String client, long amount) throws Exception {
        return post(accountant, "/api/v1/trust/withdrawals", "{'clientId':'%s','amount':%d,'method':'BANK_TRANSFER','entryDate':'%s','description':'Paid to the court registry','idempotencyKey':'%s'}"
                .formatted(client, amount, LocalDate.now(), key()));
    }

    private void approve(String id) throws Exception {
        MvcResult a = post(admin, "/api/v1/approvals/" + id + "/approve", "{}");
        Assertions.assertEquals(200, a.getResponse().getStatus(), a.getResponse().getContentAsString());
    }

    private long balance(String client) throws Exception {
        String body = mvc.perform(as(get("/api/v1/trust/accounts"), accountant)).andReturn().getResponse().getContentAsString();
        java.util.List<Number> l = JsonPath.read(body, "$.data[?(@.clientId=='" + client + "')].balance");
        return l.isEmpty() ? 0 : l.get(0).longValue();
    }

    /** An issued invoice of the given amount (no tax) for a new matter of this client. */
    private String issuedInvoice(String client, long amount) throws Exception {
        String matter = createMatter(lawyer, client, "Trust matter");
        MvcResult inv = post(accountant, "/api/v1/billing/invoices", "{'matterId':'%s','items':[{'description':'Fee','quantity':1,'unitAmount':%d}]}".formatted(matter, amount));
        String id = read(inv, "$.data.summary.id");
        Assertions.assertEquals(200, post(accountant, "/api/v1/billing/invoices/" + id + "/issue", "{}").getResponse().getStatus());
        return id;
    }

    @Test
    void depositsAreRecordedAtOnceAndTheLedgerCanNeverBeOverdrawn() throws Exception {
        people();
        String client = newClient();
        MvcResult d = deposit(client, 100000);
        Assertions.assertEquals(201, d.getResponse().getStatus(), d.getResponse().getContentAsString());
        Assertions.assertEquals(100000, balance(client));
        Assertions.assertEquals("INSUFFICIENT_TRUST_FUNDS", read(withdraw(client, 150000), "$.error.code"));
        // lawyers have no access to trust money at all
        mvc.perform(as(get("/api/v1/trust/accounts"), lawyer)).andExpect(status().isForbidden());
        Assertions.assertEquals(403, post(lawyer, "/api/v1/trust/deposits", "{'clientId':'%s','amount':1,'method':'CASH','entryDate':'%s','description':'x','idempotencyKey':'%s'}"
                .formatted(client, LocalDate.now(), key())).getResponse().getStatus());
        // the same key cannot record twice, and a future date is refused
        String same = key();
        String body = "{'clientId':'%s','amount':5000,'method':'CASH','entryDate':'%s','description':'Cash','idempotencyKey':'%s'}".formatted(client, LocalDate.now(), same);
        post(accountant, "/api/v1/trust/deposits", body);
        post(accountant, "/api/v1/trust/deposits", body);
        Assertions.assertEquals(105000, balance(client));
        Assertions.assertEquals("FUTURE_DATE", read(post(accountant, "/api/v1/trust/deposits", "{'clientId':'%s','amount':1,'method':'CASH','entryDate':'%s','description':'x','idempotencyKey':'%s'}"
                .formatted(client, LocalDate.now().plusDays(3), key())), "$.error.code"));
    }

    @Test
    void aWithdrawalOnlyHappensOnceASecondPersonApprovesIt() throws Exception {
        people();
        String client = newClient();
        deposit(client, 100000);
        MvcResult w = withdraw(client, 40000);
        Assertions.assertEquals(202, w.getResponse().getStatus(), w.getResponse().getContentAsString());
        Assertions.assertEquals(100000, balance(client)); // nothing moved yet
        Assertions.assertEquals("ALREADY_PENDING", read(withdraw(client, 1000), "$.error.code"));
        Assertions.assertEquals(403, post(accountant, "/api/v1/approvals/" + read(w, "$.data.approval.id") + "/approve", "{}").getResponse().getStatus());
        approve(read(w, "$.data.approval.id"));
        Assertions.assertEquals(60000, balance(client));
        mvc.perform(as(get("/api/v1/trust/accounts/" + client + "/entries"), accountant)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.kind=='WITHDRAWAL')].signedAmount").value(-40000));
    }

    @Test
    void trustMoneyCanPayAnInvoiceOfTheSameClientOnly() throws Exception {
        people();
        String client = newClient();
        String other = newClient();
        deposit(client, 100000);
        String invoice = issuedInvoice(client, 50000);
        String othersInvoice = issuedInvoice(other, 50000);
        mvc.perform(as(get("/api/v1/trust/accounts/" + client + "/open-invoices"), accountant)).andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].balance").value(50000));
        String k = key();
        Assertions.assertEquals("INVOICE_NOT_CLIENTS", read(post(accountant, "/api/v1/trust/invoice-payments",
                "{'clientId':'%s','invoiceId':'%s','amount':1000,'idempotencyKey':'%s'}".formatted(client, othersInvoice, key())), "$.error.code"));
        Assertions.assertEquals("OVERPAYMENT", read(post(accountant, "/api/v1/trust/invoice-payments",
                "{'clientId':'%s','invoiceId':'%s','amount':60000,'idempotencyKey':'%s'}".formatted(client, invoice, key())), "$.error.code"));
        MvcResult t = post(accountant, "/api/v1/trust/invoice-payments", "{'clientId':'%s','invoiceId':'%s','amount':30000,'idempotencyKey':'%s'}".formatted(client, invoice, k));
        Assertions.assertEquals(202, t.getResponse().getStatus(), t.getResponse().getContentAsString());
        approve(read(t, "$.data.approval.id"));
        Assertions.assertEquals(70000, balance(client));
        mvc.perform(as(get("/api/v1/billing/invoices/" + invoice), accountant)).andExpect(jsonPath("$.data.summary.status").value("PARTIALLY_PAID"))
                .andExpect(jsonPath("$.data.summary.paidAmount").value(30000)).andExpect(jsonPath("$.data.summary.balance").value(20000))
                .andExpect(jsonPath("$.data.payments[0].method").value("TRUST"));
    }

    @Test
    void aMistakeIsCorrectedByAReversalNeverByEditing() throws Exception {
        people();
        String client = newClient();
        MvcResult d = deposit(client, 20000);
        String depositId = read(d, "$.data.id");
        MvcResult r = post(accountant, "/api/v1/trust/entries/" + depositId + "/reverse", "{'reason':'Deposited to the wrong client'}");
        Assertions.assertEquals(202, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        approve(read(r, "$.data.approval.id"));
        Assertions.assertEquals(0, balance(client));
        mvc.perform(as(get("/api/v1/trust/accounts/" + client + "/entries"), accountant))
                .andExpect(jsonPath("$.data[?(@.id=='" + depositId + "')].reversed").value(true))
                .andExpect(jsonPath("$.data[?(@.kind=='REVERSAL')].signedAmount").value(-20000));
        Assertions.assertEquals("ALREADY_REVERSED", read(post(accountant, "/api/v1/trust/entries/" + depositId + "/reverse", "{'reason':'Again'}"), "$.error.code"));

        // reversing a deposit whose money has since gone out is refused when the approver acts
        MvcResult d2 = deposit(client, 10000);
        MvcResult rev = post(accountant, "/api/v1/trust/entries/" + read(d2, "$.data.id") + "/reverse", "{'reason':'Oops'}");
        MvcResult wd = withdraw(client, 10000);
        approve(read(wd, "$.data.approval.id"));
        MvcResult blocked = post(admin, "/api/v1/approvals/" + read(rev, "$.data.approval.id") + "/approve", "{}");
        Assertions.assertEquals(409, blocked.getResponse().getStatus());
        Assertions.assertEquals("INSUFFICIENT_TRUST_FUNDS", read(blocked, "$.error.code"));
    }

    @Test
    void reconciliationComparesTheBankBalanceWithEveryLedger() throws Exception {
        people();
        deposit(newClient(), 7000);
        long held = ((Number) JsonPath.read(mvc.perform(as(get("/api/v1/trust/summary"), accountant)).andReturn().getResponse().getContentAsString(), "$.data.totalHeld")).longValue();
        MvcResult ok = post(accountant, "/api/v1/trust/reconciliations", "{'periodEnd':'%s','bankBalance':%d}".formatted(LocalDate.now(), held));
        Assertions.assertEquals(201, ok.getResponse().getStatus(), ok.getResponse().getContentAsString());
        Assertions.assertEquals(0, (int) JsonPath.read(ok.getResponse().getContentAsString(), "$.data.difference"));
        MvcResult off = post(accountant, "/api/v1/trust/reconciliations", "{'periodEnd':'%s','bankBalance':%d,'notes':'Cheque not yet cleared'}".formatted(LocalDate.now(), held + 500));
        Assertions.assertEquals(500, (int) JsonPath.read(off.getResponse().getContentAsString(), "$.data.difference"));
        mvc.perform(as(get("/api/v1/trust/summary"), accountant)).andExpect(jsonPath("$.data.lastReconciliation.difference").value(500));
        Assertions.assertEquals(403, post(lawyer, "/api/v1/trust/reconciliations", "{'periodEnd':'%s','bankBalance':1}".formatted(LocalDate.now())).getResponse().getStatus());
        Assertions.assertEquals("FUTURE_DATE", read(post(accountant, "/api/v1/trust/reconciliations", "{'periodEnd':'%s','bankBalance':1}".formatted(LocalDate.now().plusDays(1))), "$.error.code"));
    }
}
