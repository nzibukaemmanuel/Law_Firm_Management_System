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
import rw.lexora.support.ApiTestBase;

/** The billing summary keeps cash, tax withheld and credit notes apart, so no figure double counts. */
class BillingSummaryIntegrationTest extends ApiTestBase {
    private String name() { return "Sm" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private MvcResult post(String token, String path, String body) throws Exception {
        return mvc.perform(as(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path), token)
                .contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn();
    }

    private long figure(String acc, String field) throws Exception {
        String body = mvc.perform(as(get("/api/v1/billing/summary"), acc)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.data." + field)).longValue();
    }

    /** An issued invoice of 100,000; returns {accountant token, invoice id}. */
    private String[] issued() throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String matter = createMatter(lawyer, createClient(lawyer, name(), "Sum"), "Summary matter");
        String inv = read(post(acc, "/api/v1/billing/invoices", "{'matterId':'%s','items':[{'description':'Fee','quantity':1,'unitAmount':100000}]}".formatted(matter)), "$.data.summary.id");
        post(acc, "/api/v1/billing/invoices/" + inv + "/issue", "{}");
        return new String[] {acc, inv};
    }
    @Test
    void taxWithheldIsCountedApartFromCash() throws Exception {
        String[] s = issued();
        long cash = figure(s[0], "collectedThisMonth");
        long withheld = figure(s[0], "withheldThisMonth");
        MvcResult r = post(s[0], "/api/v1/billing/invoices/" + s[1] + "/payments",
                "{'amount':60000,'withheldAmount':5000,'whtCertificate':'RRA-1','method':'BANK_TRANSFER','reference':'BK-%s','paidOn':'%s','idempotencyKey':'%s'}".formatted(UUID.randomUUID(), LocalDate.now(), UUID.randomUUID()));
        Assertions.assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        Assertions.assertEquals(cash + 60000, figure(s[0], "collectedThisMonth"));
        Assertions.assertEquals(withheld + 5000, figure(s[0], "withheldThisMonth"));
    }
    @Test
    void creditNotesAreCountedThisMonth() throws Exception {
        String[] s = issued();
        long credited = figure(s[0], "creditedThisMonth");
        MvcResult asked = post(s[0], "/api/v1/billing/invoices/" + s[1] + "/credit-notes", "{'amount':12000,'reason':'Fee reduced'}");
        Assertions.assertEquals(202, asked.getResponse().getStatus());
        Assertions.assertEquals(credited, figure(s[0], "creditedThisMonth")); // not counted until approved
        MvcResult ok = post(token(user("ADMINISTRATOR")), "/api/v1/approvals/" + read(asked, "$.data.approval.id") + "/approve", "{}");
        Assertions.assertEquals(200, ok.getResponse().getStatus());
        Assertions.assertEquals(credited + 12000, figure(s[0], "creditedThisMonth"));
    }
    @Test
    void aReversedPaymentLeavesBothCashAndWithheldFigures() throws Exception {
        String[] s = issued();
        long cash = figure(s[0], "collectedThisMonth");
        long withheld = figure(s[0], "withheldThisMonth");
        MvcResult r = post(s[0], "/api/v1/billing/invoices/" + s[1] + "/payments",
                "{'amount':20000,'withheldAmount':3000,'whtCertificate':'RRA-2','method':'BANK_TRANSFER','reference':'BK-%s','paidOn':'%s','idempotencyKey':'%s'}".formatted(UUID.randomUUID(), LocalDate.now(), UUID.randomUUID()));
        String payment = JsonPath.read(r.getResponse().getContentAsString(), "$.data.payments[0].id");
        MvcResult asked = post(s[0], "/api/v1/billing/invoices/" + s[1] + "/payments/" + payment + "/reverse", "{'reason':'Typed twice'}");
        post(token(user("ADMINISTRATOR")), "/api/v1/approvals/" + read(asked, "$.data.approval.id") + "/approve", "{}");
        Assertions.assertEquals(cash, figure(s[0], "collectedThisMonth"));
        Assertions.assertEquals(withheld, figure(s[0], "withheldThisMonth"));
    }
}
