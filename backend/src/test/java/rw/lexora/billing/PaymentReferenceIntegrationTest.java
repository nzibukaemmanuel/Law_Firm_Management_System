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

/** A payment keyed in by hand carries the reference from the bank or operator, and the same reference is not used twice by accident. */
class PaymentReferenceIntegrationTest extends ApiTestBase {
    private String name() { return "Rf" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private MvcResult post(String token, String path, String body) throws Exception {
        return mvc.perform(as(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path), token)
                .contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn();
    }

    /** Two issued invoices of 100,000 for one client; returns {accountant token, first invoice, second invoice}. */
    private String[] twoInvoices() throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String client = createClient(lawyer, name(), "Ref");
        String matter = createMatter(lawyer, client, "Ref matter");
        String[] ids = new String[2];
        for (int i = 0; i < 2; i++) {
            ids[i] = read(post(acc, "/api/v1/billing/invoices", "{'matterId':'%s','items':[{'description':'Fee','quantity':1,'unitAmount':100000}]}".formatted(matter)), "$.data.summary.id");
            post(acc, "/api/v1/billing/invoices/" + ids[i] + "/issue", "{}");
        }
        return new String[] {acc, ids[0], ids[1]};
    }

    private MvcResult pay(String acc, String invoice, String method, String reference, boolean confirm) throws Exception {
        String ref = reference == null ? "null" : "'" + reference + "'";
        return post(acc, "/api/v1/billing/invoices/" + invoice + "/payments",
                "{'amount':10000,'method':'%s','reference':%s,'paidOn':'%s','idempotencyKey':'%s','confirmDuplicate':%s}"
                        .formatted(method, ref, LocalDate.now(), UUID.randomUUID(), confirm));
    }
    @Test
    void aBankOrMobileMoneyPaymentWithoutAReferenceIsRefused() throws Exception {
        String[] s = twoInvoices();
        MvcResult r = pay(s[0], s[1], "MOBILE_MONEY", " ", false);
        Assertions.assertEquals(400, r.getResponse().getStatus());
        Assertions.assertEquals("REFERENCE_REQUIRED", read(r, "$.error.code"));
        Assertions.assertEquals(200, pay(s[0], s[1], "CASH", null, false).getResponse().getStatus()); // cash leaves no reference
    }
    @Test
    void theSameReferenceIsRefusedUntilThePersonConfirmsIt() throws Exception {
        String[] s = twoInvoices();
        String ref = "BK-" + UUID.randomUUID();
        Assertions.assertEquals(200, pay(s[0], s[1], "BANK_TRANSFER", ref, false).getResponse().getStatus());
        // the other invoice, upper case with stray spaces: still the same reference
        MvcResult dup = pay(s[0], s[2], "BANK_TRANSFER", "  " + ref.toUpperCase() + " ", false);
        Assertions.assertEquals(409, dup.getResponse().getStatus());
        Assertions.assertEquals("DUPLICATE_REFERENCE", read(dup, "$.error.code"));
        Assertions.assertEquals(0, jdbc.queryForObject("select count(*) from payments where invoice_id = ?::uuid", Integer.class, s[2]));
        Assertions.assertEquals(200, pay(s[0], s[2], "BANK_TRANSFER", ref, true).getResponse().getStatus());
    }
    @Test
    void theFormCanAskWhereAReferenceWasUsed() throws Exception {
        String[] s = twoInvoices();
        String ref = "MM-" + UUID.randomUUID();
        mvc.perform(as(get("/api/v1/billing/payments/reference-check").param("reference", ref), s[0])).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));
        pay(s[0], s[1], "MOBILE_MONEY", ref, false);
        mvc.perform(as(get("/api/v1/billing/payments/reference-check").param("reference", ref.toLowerCase()), s[0])).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1)).andExpect(jsonPath("$.data[0].amount").value(10000));
        // a lawyer may not record payments, so may not probe references
        mvc.perform(as(get("/api/v1/billing/payments/reference-check").param("reference", ref), token(user("LAWYER")))).andExpect(status().isForbidden());
    }
}
