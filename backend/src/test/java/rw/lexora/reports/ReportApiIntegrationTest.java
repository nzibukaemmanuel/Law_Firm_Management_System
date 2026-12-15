package rw.lexora.reports;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import rw.lexora.support.ApiTestBase;

class ReportApiIntegrationTest extends ApiTestBase {
    private String name() { return "Rp" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    @Test
    void reportsAreLimitedToTheirPermissions() throws Exception {
        String mp = token(user("MANAGING_PARTNER"));
        String acc = token(user("ACCOUNTANT"));
        String lawyer = token(user("LAWYER"));
        String rec = token(user("RECEPTIONIST"));
        for (String r : new String[] {"operations", "finance", "staff"}) {
            mvc.perform(as(get("/api/v1/reports/" + r), mp)).andExpect(status().isOk());
            mvc.perform(as(get("/api/v1/reports/" + r), lawyer)).andExpect(status().isForbidden());
            mvc.perform(as(get("/api/v1/reports/" + r), rec)).andExpect(status().isForbidden());
            mvc.perform(as(get("/api/v1/reports/" + r + ".csv"), lawyer)).andExpect(status().isForbidden());
        }
        mvc.perform(as(get("/api/v1/reports/finance"), acc)).andExpect(status().isOk());
        mvc.perform(as(get("/api/v1/reports/operations"), acc)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/reports/finance")).andExpect(status().isUnauthorized());
    }

    @Test
    void financeReportReflectsRealInvoicesAndPayments() throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String matter = createMatter(lawyer, createClient(lawyer, name(), "Rep"), "Report matter");
        String inv = read(mvc.perform(as(post("/api/v1/billing/invoices"), acc).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'matterId':'%s','dueDate':'%s','items':[{'description':'Fee','quantity':1,'unitAmount':40000}]}"
                        .formatted(matter, LocalDate.now().minusDays(45))))).andReturn(), "$.data.summary.id");
        mvc.perform(as(post("/api/v1/billing/invoices/" + inv + "/issue"), acc)).andExpect(status().isOk());
        mvc.perform(as(post("/api/v1/billing/invoices/" + inv + "/payments"), acc).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'amount':10000,'method':'CASH','paidOn':'%s','idempotencyKey':'rep-key-%s'}".formatted(LocalDate.now(), UUID.randomUUID()))))
                .andExpect(status().isOk());

        MvcResult r = mvc.perform(as(get("/api/v1/reports/finance"), acc)).andExpect(status().isOk()).andReturn();
        // current month: at least this invoice issued and this payment collected
        String body = r.getResponse().getContentAsString();
        Assertions.assertTrue((int) read(r, "$.data.sections[0].rows[11].a") >= 40000, body);
        Assertions.assertTrue((int) read(r, "$.data.sections[0].rows[11].b") >= 10000, body);
        // 45 days overdue falls in the 31-60 bucket with a 30,000 balance (others may add to it)
        Assertions.assertEquals("31-60 days overdue", read(r, "$.data.sections[1].rows[2].label"));
        Assertions.assertTrue((int) read(r, "$.data.sections[1].rows[2].b") >= 30000);
    }

    @Test
    void csvExportIsAttachmentAndNeutralisesFormulas() throws Exception {
        String mp = token(user("MANAGING_PARTNER"));
        mvc.perform(as(get("/api/v1/reports/operations.csv"), mp)).andExpect(status().isOk())
                .andExpect(header().string("Content-Type", org.hamcrest.Matchers.startsWith("text/csv")))
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("attachment")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Matters opened and closed by month")));
        Assertions.assertEquals("\"'=HYPERLINK(\"\"x\"\")\"", ReportController.cell("=HYPERLINK(\"x\")"));
        Assertions.assertEquals("\"'+1\"", ReportController.cell("+1"));
        Assertions.assertEquals("\"Plain, text\"", ReportController.cell("Plain, text"));
    }

    @Test
    void excelAndPdfExportsAreAttachmentsLimitedToTheirPermissions() throws Exception {
        String mp = token(user("MANAGING_PARTNER"));
        String acc = token(user("ACCOUNTANT"));
        String lawyer = token(user("LAWYER"));

        MvcResult xlsx = mvc.perform(as(get("/api/v1/reports/operations.xlsx"), mp)).andExpect(status().isOk())
                .andExpect(header().string("Content-Type", org.hamcrest.Matchers.containsString("spreadsheetml")))
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("operations-report.xlsx"))).andReturn();
        try (var wb = new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(xlsx.getResponse().getContentAsByteArray()))) {
            var sheet = wb.getSheetAt(0);
            StringBuilder all = new StringBuilder();
            sheet.forEach(row -> row.forEach(c -> all.append(c.getCellType() == org.apache.poi.ss.usermodel.CellType.NUMERIC ? "#" : c.getStringCellValue()).append('|')));
            Assertions.assertTrue(all.toString().contains("Matters by status"), all.toString());
            Assertions.assertTrue(all.toString().contains("#"), "figures are numeric cells");
        }

        MvcResult pdf = mvc.perform(as(get("/api/v1/reports/finance.pdf"), acc)).andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/pdf"))
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("finance-report.pdf"))).andReturn();
        Assertions.assertEquals("%PDF", new String(pdf.getResponse().getContentAsByteArray(), 0, 4, java.nio.charset.StandardCharsets.US_ASCII));

        for (String url : new String[] {"/api/v1/reports/operations.xlsx", "/api/v1/reports/operations.pdf", "/api/v1/reports/finance.xlsx"}) {
            mvc.perform(as(get(url), lawyer)).andExpect(status().isForbidden());
        }
        mvc.perform(as(get("/api/v1/reports/operations.pdf"), acc)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/reports/staff.xlsx")).andExpect(status().isUnauthorized());
    }

    @Test
    void operationsReportShowsMatterCounts() throws Exception {
        String lawyer = token(user("LAWYER"));
        createMatter(lawyer, createClient(lawyer, name(), "Ops"), "Ops matter");
        String mp = token(user("MANAGING_PARTNER"));
        mvc.perform(as(get("/api/v1/reports/operations"), mp)).andExpect(jsonPath("$.data.sections[0].rows.length()").value(12))
                .andExpect(jsonPath("$.data.sections[2].rows.length()").value(4))
                .andExpect(jsonPath("$.data.sections[3].rows[0].a").isNumber());
    }
}
