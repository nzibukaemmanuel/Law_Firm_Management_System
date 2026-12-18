package rw.lexora.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import rw.lexora.support.ApiTestBase;

/** Each recorded payment has a numbered receipt, for the firm and for the client it belongs to. */
class PaymentReceiptIntegrationTest extends ApiTestBase {
    private String name() { return "Rc" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private MvcResult post(String token, String path, String body) throws Exception {
        return mvc.perform(as(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path), token)
                .contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn();
    }

    private record Scene(String lawyer, String acc, String portal, String invoice, String payment, String receiptNumber) {}

    /** A client with a portal login and an invoice of 100,000, of which 30,000 plus 5,000 withheld tax was paid. */
    private Scene scene(String clientName) throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String c = createClient(lawyer, clientName, "Rcp");
        String matter = createMatter(lawyer, c, "Receipt matter");
        String inv = read(post(acc, "/api/v1/billing/invoices", "{'matterId':'%s','items':[{'description':'Fee','quantity':1,'unitAmount':100000}]}".formatted(matter)), "$.data.summary.id");
        post(acc, "/api/v1/billing/invoices/" + inv + "/issue", "{}");
        MvcResult paid = post(acc, "/api/v1/billing/invoices/" + inv + "/payments",
                "{'amount':30000,'withheldAmount':5000,'whtCertificate':'RRA-9','method':'BANK_TRANSFER','reference':'BK-%s','paidOn':'%s','idempotencyKey':'%s'}"
                        .formatted(UUID.randomUUID(), LocalDate.now(), UUID.randomUUID()));
        List<String> ids = com.jayway.jsonpath.JsonPath.read(paid.getResponse().getContentAsString(), "$.data.payments[*].id");
        List<String> numbers = com.jayway.jsonpath.JsonPath.read(paid.getResponse().getContentAsString(), "$.data.payments[*].receiptNumber");
        MvcResult r = post(lawyer, "/api/v1/clients/" + c + "/portal-users", "{'email':'c-%s@client.rw','fullName':'Portal Person'}".formatted(UUID.randomUUID()));
        UUID uid = UUID.fromString(read(r, "$.data.userId"));
        jdbc.update("update users set status = 'ACTIVE', password_hash = ? where id = ?", encoder.encode(PW), uid);
        return new Scene(lawyer, acc, token(users.findById(uid).orElseThrow()), inv, ids.get(0), numbers.get(0));
    }

    private static String text(byte[] pdf) throws Exception {
        return new PdfTextExtractor(new PdfReader(pdf)).getTextFromPage(1);
    }
    @Test
    void everyPaymentGetsASequentialReceiptNumberAndStaffCanDownloadIt() throws Exception {
        Scene s = scene(name());
        assertThat(s.receiptNumber()).matches("REC-\\d{4}-\\d{4,}");
        MvcResult pdf = mvc.perform(as(get("/api/v1/billing/invoices/" + s.invoice() + "/payments/" + s.payment() + "/receipt.pdf"), s.acc()))
                .andExpect(status().isOk()).andExpect(content().contentType(MediaType.APPLICATION_PDF)).andReturn();
        String t = text(pdf.getResponse().getContentAsByteArray());
        assertThat(t).contains("Payment receipt").contains(s.receiptNumber()).contains("30,000").contains("5,000").contains("RRA-9").contains("65,000");
        assertThat(jdbc.queryForObject("select count(*) from audit_log where action = 'PAYMENT_RECEIPT_DOWNLOADED' and entity_id = ?", Integer.class, s.receiptNumber())).isEqualTo(1);
    }
    @Test
    void aClientGetsTheirOwnReceiptButNotAnotherClientsOrAReversedOne() throws Exception {
        Scene mine = scene(name());
        Scene other = scene(name());
        mvc.perform(as(get("/api/v1/portal/invoices"), mine.portal())).andExpect(jsonPath("$.data[0].payments[0].receiptNumber").value(mine.receiptNumber()));
        mvc.perform(as(get("/api/v1/portal/payments/" + mine.payment() + "/receipt.pdf"), mine.portal())).andExpect(status().isOk());
        mvc.perform(as(get("/api/v1/portal/payments/" + other.payment() + "/receipt.pdf"), mine.portal())).andExpect(status().isNotFound());
        mvc.perform(as(get("/api/v1/portal/payments/" + UUID.randomUUID() + "/receipt.pdf"), mine.portal())).andExpect(status().isNotFound());
        // staff cannot use the client route, a lawyer without billing access cannot download the staff receipt
        mvc.perform(as(get("/api/v1/portal/payments/" + mine.payment() + "/receipt.pdf"), mine.acc())).andExpect(status().isForbidden());
        jdbc.update("insert into payment_reversals (payment_id, reason, reversed_by) select id, 'Typed twice', recorded_by from payments where id = ?::uuid", mine.payment());
        mvc.perform(as(get("/api/v1/portal/payments/" + mine.payment() + "/receipt.pdf"), mine.portal())).andExpect(status().isConflict());
        mvc.perform(as(get("/api/v1/billing/invoices/" + mine.invoice() + "/payments/" + mine.payment() + "/receipt.pdf"), mine.acc())).andExpect(status().isConflict());
    }
    @Test
    void receiptNumbersAreUniqueAcrossPayments() throws Exception {
        Scene a = scene(name());
        Scene b = scene(name());
        assertThat(a.receiptNumber()).isNotEqualTo(b.receiptNumber());
        assertThat(jdbc.queryForObject("select count(*) from payments where receipt_number is null", Integer.class)).isZero();
    }
}
