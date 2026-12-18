package rw.lexora.billing;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.jayway.jsonpath.JsonPath;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import rw.lexora.support.ApiTestBase;

/** One payment from a client shared over several of their invoices. */
class SplitPaymentRulesIntegrationTest extends ApiTestBase {
    private String name() { return "Sp" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private ResultActions send(String token, String path, String body) throws Exception {
        return mvc.perform(as(post(path), token).contentType(MediaType.APPLICATION_JSON).content(json(body)));
    }

    private String body(String key, String ref, String... allocations) {
        return "{'method':'BANK_TRANSFER','reference':'%s','paidOn':'%s','idempotencyKey':'%s','allocations':[%s]}".formatted(ref, LocalDate.now(), key, String.join(",", allocations));
    }

    private String alloc(String invoice, long amount) { return "{'invoiceId':'%s','amount':%d}".formatted(invoice, amount); }

    /** An issued invoice of 100,000 for the client; returns its id. */
    private String invoice(String acc, String matter) throws Exception {
        String inv = JsonPath.read(send(acc, "/api/v1/billing/invoices", "{'matterId':'%s','items':[{'description':'Fee','quantity':1,'unitAmount':100000}]}".formatted(matter))
                .andReturn().getResponse().getContentAsString(), "$.data.summary.id");
        send(acc, "/api/v1/billing/invoices/" + inv + "/issue", "{}");
        return inv;
    }

    private long balance(String acc, String invoice) throws Exception {
        String b = mvc.perform(as(get("/api/v1/billing/invoices/" + invoice), acc)).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(b, "$.data.summary.balance")).longValue();
    }

    private String key() { return "sp-" + UUID.randomUUID(); }

    @Test
    void onlyOneClientAndEachInvoiceOnce() throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String a = invoice(acc, createMatter(lawyer, createClient(lawyer, name(), "A"), "One"));
        String b = invoice(acc, createMatter(lawyer, createClient(lawyer, name(), "B"), "Two"));
        send(acc, "/api/v1/billing/payments/split", body(key(), "BK-" + UUID.randomUUID(), alloc(a, 1000), alloc(b, 1000)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("DIFFERENT_CLIENTS"));
        send(acc, "/api/v1/billing/payments/split", body(key(), "BK-" + UUID.randomUUID(), alloc(a, 1000), alloc(a, 1000)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("DUPLICATE_INVOICE"));
        send(acc, "/api/v1/billing/payments/split", body(key(), "BK-" + UUID.randomUUID(), alloc(UUID.randomUUID().toString(), 1000))).andExpect(status().isNotFound());
        Assertions.assertEquals(100000, balance(acc, a));
    }

    @Test
    void aReferenceUsedBeforeIsWarnedOnceForTheWholeSum() throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String client = createClient(lawyer, name(), "Dup");
        String a = invoice(acc, createMatter(lawyer, client, "One"));
        String b = invoice(acc, createMatter(lawyer, client, "Two"));
        String ref = "BK-" + UUID.randomUUID();
        send(acc, "/api/v1/billing/payments/split", body(key(), ref, alloc(a, 10000))).andExpect(status().isOk());
        send(acc, "/api/v1/billing/payments/split", body(key(), ref, alloc(b, 10000))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("DUPLICATE_REFERENCE"));
        send(acc, "/api/v1/billing/payments/split", body(key(), ref, alloc(b, 10000)).replace("'allocations'", "'confirmDuplicate':true,'allocations'")).andExpect(status().isOk());
    }

    @Test
    void openInvoicesOfAClientAndPermissions() throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String client = createClient(lawyer, name(), "Open");
        String a = invoice(acc, createMatter(lawyer, client, "One"));
        mvc.perform(as(get("/api/v1/billing/clients/" + client + "/open-invoices"), acc)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(a)).andExpect(jsonPath("$.data[0].balance").value(100000));
        send(lawyer, "/api/v1/billing/payments/split", body(key(), "BK-" + UUID.randomUUID(), alloc(a, 1000))).andExpect(status().isForbidden());
        mvc.perform(as(get("/api/v1/billing/clients/" + client + "/open-invoices"), lawyer)).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/billing/payments/split").contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
        send(acc, "/api/v1/billing/payments/split", "{'method':'CASH','paidOn':'%s','idempotencyKey':'%s','allocations':[]}".formatted(LocalDate.now(), key())).andExpect(status().isBadRequest());
    }
}
