package rw.lexora.reports;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.jayway.jsonpath.JsonPath;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import rw.lexora.support.ApiTestBase;

/** The finance report shows tax withheld by clients apart from cash collected. */
class FinanceWithheldReportIntegrationTest extends ApiTestBase {
    private String name() { return "Wh" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private MvcResult post(String token, String path, String body) throws Exception {
        return mvc.perform(as(MockMvcRequestBuilders.post(path), token).contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn();
    }

    private String report(String token, String path) throws Exception {
        return mvc.perform(as(get(path), token)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private long month(String body, int section, String field) {
        return ((Number) JsonPath.read(body, "$.data.sections[" + section + "].rows[11]." + field)).longValue();
    }

    @Test
    void taxWithheldHasItsOwnSectionAndIsNotCountedAsCash() throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String clientName = name();
        String matter = createMatter(lawyer, createClient(lawyer, clientName, "Wht"), "Withholding matter");
        String inv = read(post(acc, "/api/v1/billing/invoices", "{'matterId':'%s','items':[{'description':'Fee','quantity':1,'unitAmount':100000}]}".formatted(matter)), "$.data.summary.id");
        post(acc, "/api/v1/billing/invoices/" + inv + "/issue", "{}");
        String before = report(acc, "/api/v1/reports/finance");
        MvcResult paid = post(acc, "/api/v1/billing/invoices/" + inv + "/payments",
                "{'amount':60000,'withheldAmount':5000,'whtCertificate':'RRA-77','method':'BANK_TRANSFER','reference':'BK-%s','paidOn':'%s','idempotencyKey':'%s'}"
                        .formatted(UUID.randomUUID(), LocalDate.now(), UUID.randomUUID()));
        Assertions.assertEquals(200, paid.getResponse().getStatus(), paid.getResponse().getContentAsString());
        String after = report(acc, "/api/v1/reports/finance");
        Assertions.assertEquals("Tax withheld by clients and credit notes, by month", JsonPath.read(after, "$.data.sections[4].heading"));
        Assertions.assertEquals(month(before, 4, "a") + 5000, month(after, 4, "a"));
        Assertions.assertEquals(month(before, 0, "b") + 60000, month(after, 0, "b")); // collected counts the cash only
        Assertions.assertEquals("Tax withheld by client, this year", JsonPath.read(after, "$.data.sections[5].heading"));
        Assertions.assertEquals(5000, ((java.util.List<?>) JsonPath.read(after, "$.data.sections[5].rows[?(@.label=='" + clientName + " Wht')].b")).stream().mapToLong(o -> ((Number) o).longValue()).sum());
    }

    @Test
    void aReversedPaymentLeavesTheWithheldFigures() throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String matter = createMatter(lawyer, createClient(lawyer, name(), "Rev"), "Reversed withholding");
        String inv = read(post(acc, "/api/v1/billing/invoices", "{'matterId':'%s','items':[{'description':'Fee','quantity':1,'unitAmount':50000}]}".formatted(matter)), "$.data.summary.id");
        post(acc, "/api/v1/billing/invoices/" + inv + "/issue", "{}");
        String before = report(acc, "/api/v1/reports/finance");
        MvcResult r = post(acc, "/api/v1/billing/invoices/" + inv + "/payments",
                "{'amount':20000,'withheldAmount':3000,'whtCertificate':'RRA-78','method':'BANK_TRANSFER','reference':'BK-%s','paidOn':'%s','idempotencyKey':'%s'}"
                        .formatted(UUID.randomUUID(), LocalDate.now(), UUID.randomUUID()));
        String payment = JsonPath.read(r.getResponse().getContentAsString(), "$.data.payments[0].id");
        MvcResult asked = post(acc, "/api/v1/billing/invoices/" + inv + "/payments/" + payment + "/reverse", "{'reason':'Typed twice'}");
        post(token(user("ADMINISTRATOR")), "/api/v1/approvals/" + read(asked, "$.data.approval.id") + "/approve", "{}");
        String after = report(acc, "/api/v1/reports/finance");
        Assertions.assertEquals(month(before, 4, "a"), month(after, 4, "a"));
    }

    @Test
    void theCsvDownloadCarriesBothNewTables() throws Exception {
        String csv = mvc.perform(as(get("/api/v1/reports/finance.csv"), token(user("ACCOUNTANT")))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        Assertions.assertTrue(csv.contains("Tax withheld by clients and credit notes, by month"), csv);
        Assertions.assertTrue(csv.contains("Tax withheld by client, this year"), csv);
    }

    @Test
    void creditNotesAreShownByMonthAndExportsStillWork() throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String matter = createMatter(lawyer, createClient(lawyer, name(), "Cn"), "Credit matter");
        String inv = read(post(acc, "/api/v1/billing/invoices", "{'matterId':'%s','items':[{'description':'Fee','quantity':1,'unitAmount':80000}]}".formatted(matter)), "$.data.summary.id");
        post(acc, "/api/v1/billing/invoices/" + inv + "/issue", "{}");
        String before = report(acc, "/api/v1/reports/finance");
        MvcResult asked = post(acc, "/api/v1/billing/invoices/" + inv + "/credit-notes", "{'amount':12000,'reason':'Fee reduced'}");
        post(token(user("ADMINISTRATOR")), "/api/v1/approvals/" + read(asked, "$.data.approval.id") + "/approve", "{}");
        String after = report(acc, "/api/v1/reports/finance");
        Assertions.assertEquals(month(before, 4, "b") + 12000, month(after, 4, "b"));
        for (String f : new String[] {"csv", "xlsx", "pdf"}) mvc.perform(as(get("/api/v1/reports/finance." + f), acc)).andExpect(status().isOk());
        mvc.perform(as(get("/api/v1/reports/finance"), lawyer)).andExpect(status().isForbidden());
    }
}
