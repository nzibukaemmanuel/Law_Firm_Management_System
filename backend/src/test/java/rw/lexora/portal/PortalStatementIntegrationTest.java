package rw.lexora.portal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import rw.lexora.identity.domain.User;
import rw.lexora.support.ApiTestBase;

/** A client can download their own invoices and an account statement as PDFs, and nobody else's. */
class PortalStatementIntegrationTest extends ApiTestBase {
    private String name() { return "St" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private MvcResult postJson(String token, String path, String body) throws Exception {
        return mvc.perform(as(post(path), token).contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn();
    }

    private String portalLogin(String staff, String clientId) throws Exception {
        MvcResult r = postJson(staff, "/api/v1/clients/" + clientId + "/portal-users",
                "{'email':'c-%s@client.rw','fullName':'Portal Person'}".formatted(UUID.randomUUID()));
        UUID uid = UUID.fromString(read(r, "$.data.userId"));
        jdbc.update("update users set status = 'ACTIVE', password_hash = ? where id = ?", encoder.encode(PW), uid);
        User u = users.findById(uid).orElseThrow();
        return token(u);
    }

    private String issued(String acc, String matter, String description, long amount) throws Exception {
        String id = read(postJson(acc, "/api/v1/billing/invoices",
                "{'matterId':'%s','items':[{'description':'%s','quantity':1,'unitAmount':%d}]}".formatted(matter, description, amount)),
                "$.data.summary.id");
        postJson(acc, "/api/v1/billing/invoices/" + id + "/issue", "{}");
        return id;
    }

    private static String text(byte[] pdf) throws Exception {
        PdfReader reader = new PdfReader(pdf);
        StringBuilder sb = new StringBuilder();
        for (int p = 1; p <= reader.getNumberOfPages(); p++) sb.append(new PdfTextExtractor(reader).getTextFromPage(p));
        return sb.toString();
    }

    @Test
    void clientDownloadsTheirInvoiceAndStatementButNotDraftsOrOthers() throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String c = createClient(lawyer, name(), "Stm");
        String m = createMatter(lawyer, c, "Statement matter");
        String rivalMatter = createMatter(lawyer, createClient(lawyer, name(), "Rival"), "Rival matter");
        String inv = issued(acc, m, "Drafting fee", 50000);
        postJson(acc, "/api/v1/billing/invoices/" + inv + "/payments",
                "{'amount':20000,'method':'MOBILE_MONEY','reference':'MM777-%s','paidOn':'%s','idempotencyKey':'key-%s'}".formatted(UUID.randomUUID(), LocalDate.now(), UUID.randomUUID()));
        String draft = read(postJson(acc, "/api/v1/billing/invoices", "{'matterId':'%s','items':[{'description':'Draft','quantity':1,'unitAmount':1}]}".formatted(m)), "$.data.summary.id");
        String rival = issued(acc, rivalMatter, "Rival fee", 9000);
        String portal = portalLogin(lawyer, c);

        MvcResult one = mvc.perform(as(get("/api/v1/portal/invoices/" + inv + "/pdf"), portal)).andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF)).andReturn();
        assertThat(text(one.getResponse().getContentAsByteArray())).contains("Drafting fee");

        mvc.perform(as(get("/api/v1/portal/invoices/" + draft + "/pdf"), portal)).andExpect(status().isNotFound());
        mvc.perform(as(get("/api/v1/portal/invoices/" + rival + "/pdf"), portal)).andExpect(status().isNotFound());

        MvcResult st = mvc.perform(as(get("/api/v1/portal/statement.pdf"), portal)).andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF)).andReturn();
        String s = text(st.getResponse().getContentAsByteArray());
        assertThat(s).contains("Account statement").contains("MM777-").contains("50,000").contains("30,000")
                .doesNotContain("Rival");
        assertThat(jdbc.queryForObject("select count(*) from audit_log where action = 'PORTAL_STATEMENT_DOWNLOADED' and entity_id = ?",
                Integer.class, c)).isEqualTo(1);
    }

    /** An issued invoice of 100,000 with a credit of 10,000, a payment of 80,000 + 5,000 tax withheld and a refund of 10,000. */
    private String settledInvoice(String acc, String matter, String reference) throws Exception {
        String inv = issued(acc, matter, "Complex fee", 100000);
        UUID by = jdbc.queryForObject("select id from users where email = (select email from users order by created_at limit 1)", UUID.class);
        jdbc.update("insert into payments (invoice_id, amount, withheld_amount, wht_certificate, method, reference, paid_on, idempotency_key, recorded_by) values (?::uuid, 80000, 5000, 'RRA-77', 'BANK_TRANSFER', ?, current_date, ?, ?)", inv, reference, "stm-" + UUID.randomUUID(), by);
        jdbc.update("insert into refunds (invoice_id, amount, method, reference, refunded_on, reason, idempotency_key, recorded_by) values (?::uuid, 10000, 'BANK_TRANSFER', 'RF-1', current_date, 'Overpaid', ?, ?)", inv, "stm-" + UUID.randomUUID(), by);
        jdbc.update("update invoices set credited_amount = 10000, paid_amount = 80000, withheld_amount = 5000, refunded_amount = 10000, status = 'PARTIALLY_PAID' where id = ?::uuid", inv);
        return inv;
    }

    @Test
    void theStatementAddsUpWithCreditsTaxWithheldAndRefunds() throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String c = createClient(lawyer, name(), "Add");
        settledInvoice(acc, createMatter(lawyer, c, "Add matter"), "BK-ADD-" + UUID.randomUUID());
        String portal = portalLogin(lawyer, c);
        MvcResult st = mvc.perform(as(get("/api/v1/portal/statement.pdf"), portal)).andExpect(status().isOk()).andReturn();
        String s = text(st.getResponse().getContentAsByteArray());
        // total 100,000 less credit 10,000 less paid 70,000 (80,000 received, 10,000 refunded) less tax withheld 5,000 = 15,000 owed
        assertThat(s).contains("100,000").contains("Credit notes").contains("10,000").contains("70,000").contains("Tax withheld").contains("5,000").contains("15,000");
    }

    @Test
    void theStatementListsTheCertificateAndTheRefundAndLeavesOutReversedPayments() throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String c = createClient(lawyer, name(), "Lst");
        String matter = createMatter(lawyer, c, "List matter");
        String ref = "BK-LST-" + UUID.randomUUID();
        String inv = settledInvoice(acc, matter, ref);
        String ghost = "GHOST-" + UUID.randomUUID();
        UUID by = jdbc.queryForObject("select recorded_by from payments where invoice_id = ?::uuid", UUID.class, inv);
        UUID gp = UUID.randomUUID();
        jdbc.update("insert into payments (id, invoice_id, amount, method, reference, paid_on, idempotency_key, recorded_by) values (?, ?::uuid, 1, 'CASH', ?, current_date, ?, ?)", gp, inv, ghost, "stm-" + UUID.randomUUID(), by);
        jdbc.update("insert into payment_reversals (payment_id, reason, reversed_by) values (?, 'Typed twice', ?)", gp, by);
        String s = text(mvc.perform(as(get("/api/v1/portal/statement.pdf"), portalLogin(lawyer, c))).andReturn().getResponse().getContentAsByteArray());
        assertThat(s).contains(ref).contains("RRA-77").contains("Refunds paid back").contains("RF-1").doesNotContain(ghost);
    }

    @Test
    void periodsAreChecked() throws Exception {
        String lawyer = token(user("LAWYER"));
        String portal = portalLogin(lawyer, createClient(lawyer, name(), "Per"));
        mvc.perform(as(get("/api/v1/portal/statement.pdf?from=2026-12-01&to=2026-01-01"), portal)).andExpect(status().isBadRequest());
        mvc.perform(as(get("/api/v1/portal/statement.pdf?from=2000-01-01&to=2026-01-01"), portal)).andExpect(status().isBadRequest());
        mvc.perform(as(get("/api/v1/portal/statement.pdf?from=2026-01-01&to=2026-06-01"), portal)).andExpect(status().isOk());
        mvc.perform(as(get("/api/v1/portal/statement.pdf"), token(user("LAWYER")))).andExpect(status().isForbidden());
    }
}
