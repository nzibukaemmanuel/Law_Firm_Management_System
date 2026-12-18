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
class SplitPaymentIntegrationTest extends ApiTestBase {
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
    void oneSumIsSharedOverTwoInvoicesOfTheSameClient() throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String client = createClient(lawyer, name(), "Split");
        String a = invoice(acc, createMatter(lawyer, client, "First"));
        String b = invoice(acc, createMatter(lawyer, client, "Second"));
        String ref = "BK-" + UUID.randomUUID();
        MvcResult r = send(acc, "/api/v1/billing/payments/split", body(key(), ref, alloc(a, 100000), alloc(b, 40000))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(140000)).andExpect(jsonPath("$.data.applied.length()").value(2))
                .andExpect(jsonPath("$.data.applied[0].status").value("PAID")).andExpect(jsonPath("$.data.applied[1].status").value("PARTIALLY_PAID"))
                .andExpect(jsonPath("$.data.applied[1].balance").value(60000)).andReturn();
        Assertions.assertNotNull(JsonPath.read(r.getResponse().getContentAsString(), "$.data.group"));
        Assertions.assertEquals(0, balance(acc, a));
        Assertions.assertEquals(60000, balance(acc, b));
        mvc.perform(as(get("/api/v1/billing/invoices/" + b), acc)).andExpect(jsonPath("$.data.payments[0].splitCount").value(2))
                .andExpect(jsonPath("$.data.payments[0].reference").value(ref));
        Integer receipts = jdbc.queryForObject("select count(distinct receipt_number) from payments where reference = ?", Integer.class, ref);
        Assertions.assertEquals(2, receipts);
    }

    @Test
    void sendingTheSameKeyAgainRecordsNothingTwice() throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String client = createClient(lawyer, name(), "Retry");
        String a = invoice(acc, createMatter(lawyer, client, "One"));
        String b = invoice(acc, createMatter(lawyer, client, "Two"));
        String k = key();
        String req = body(k, "BK-" + UUID.randomUUID(), alloc(a, 30000), alloc(b, 20000));
        send(acc, "/api/v1/billing/payments/split", req).andExpect(status().isOk());
        send(acc, "/api/v1/billing/payments/split", req).andExpect(status().isOk());
        Assertions.assertEquals(70000, balance(acc, a));
        Assertions.assertEquals(80000, balance(acc, b));
    }

    @Test
    void ifOnePartFailsNothingIsRecorded() throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String client = createClient(lawyer, name(), "Atomic");
        String a = invoice(acc, createMatter(lawyer, client, "One"));
        String b = invoice(acc, createMatter(lawyer, client, "Two"));
        send(acc, "/api/v1/billing/payments/split", body(key(), "BK-" + UUID.randomUUID(), alloc(a, 50000), alloc(b, 150000)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.error.code").value("OVERPAYMENT"));
        Assertions.assertEquals(100000, balance(acc, a));
        Assertions.assertEquals(100000, balance(acc, b));
    }
}
