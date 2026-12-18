package rw.lexora.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import rw.lexora.support.ApiTestBase;

/** A bank slip or screenshot is kept with the payment it proves; only people who record payments add it. */
class PaymentProofIntegrationTest extends ApiTestBase {
    static final byte[] PDF = "%PDF-1.4\n1 0 obj<<>>endobj\ntrailer<<>>\n%%EOF".getBytes(StandardCharsets.US_ASCII);

    private String name() { return "Pf" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private MvcResult post(String token, String path, String body) throws Exception {
        return mvc.perform(as(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path), token)
                .contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn();
    }

    private record Scene(String lawyer, String acc, String client, String matter, String invoice, String payment) {}

    private String invoice(String acc, String matter, long amount) throws Exception {
        String inv = read(post(acc, "/api/v1/billing/invoices", "{'matterId':'%s','items':[{'description':'Fee','quantity':1,'unitAmount':%d}]}".formatted(matter, amount)), "$.data.summary.id");
        post(acc, "/api/v1/billing/invoices/" + inv + "/issue", "{}");
        return inv;
    }

    private String pay(String acc, String inv, long amount) throws Exception {
        MvcResult r = post(acc, "/api/v1/billing/invoices/" + inv + "/payments",
                "{'amount':%d,'method':'BANK_TRANSFER','reference':'BK-%s','paidOn':'%s','idempotencyKey':'%s'}".formatted(amount, UUID.randomUUID(), LocalDate.now(), UUID.randomUUID()));
        List<String> ids = com.jayway.jsonpath.JsonPath.read(r.getResponse().getContentAsString(), "$.data.payments[*].id");
        return ids.get(ids.size() - 1);
    }

    /** An issued invoice of 100,000 with a payment of 10,000 recorded by an accountant. */
    private Scene scene() throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String client = createClient(lawyer, name(), "Prf");
        String matter = createMatter(lawyer, client, "Proof matter");
        String inv = invoice(acc, matter, 100000);
        return new Scene(lawyer, acc, client, matter, inv, pay(acc, inv, 10000));
    }

    private MvcResult attach(String token, Scene s, String filename, String type, byte[] bytes) throws Exception {
        return mvc.perform(as(multipart("/api/v1/billing/invoices/" + s.invoice() + "/payments/" + s.payment() + "/proofs")
                .file(new MockMultipartFile("file", filename, type, bytes)), token)).andReturn();
    }
    @Test
    void aProofIsKeptWithThePaymentAndOpenedAgain() throws Exception {
        Scene s = scene();
        MvcResult r = attach(s.acc(), s, "slip.pdf", "application/pdf", PDF);
        assertThat(r.getResponse().getStatus()).isEqualTo(201);
        String proof = read(r, "$.data.payments[0].proofs[0].id");
        assertThat((String) read(r, "$.data.payments[0].proofs[0].filename")).isEqualTo("slip.pdf");
        MvcResult file = mvc.perform(as(get("/api/v1/billing/invoices/" + s.invoice() + "/payments/" + s.payment() + "/proofs/" + proof), s.acc()))
                .andExpect(status().isOk()).andReturn();
        assertThat(file.getResponse().getContentAsByteArray()).isEqualTo(PDF);
        assertThat(jdbc.queryForObject("select count(*) from audit_log where action = 'PAYMENT_PROOF_ADDED' and entity_id = ?", Integer.class, s.invoice())).isEqualTo(1);
    }
    @Test
    void onlyAPaymentRecorderMayAddAProofAndTheFileIsChecked() throws Exception {
        Scene s = scene();
        assertThat(attach(s.lawyer(), s, "slip.pdf", "application/pdf", PDF).getResponse().getStatus()).isEqualTo(403);
        int bad = attach(s.acc(), s, "run.exe", "application/octet-stream", "MZ not allowed".getBytes(StandardCharsets.US_ASCII)).getResponse().getStatus();
        assertThat(bad).isBetween(400, 499);
        assertThat(jdbc.queryForObject("select count(*) from payment_proofs where payment_id = ?::uuid", Integer.class, s.payment())).isZero();
    }
    @Test
    void aPaymentKeepsAtMostThreeProofsAndOnlyItsOwnInvoiceCanUseThem() throws Exception {
        Scene s = scene();
        for (int i = 0; i < 3; i++) assertThat(attach(s.acc(), s, "p" + i + ".pdf", "application/pdf", PDF).getResponse().getStatus()).isEqualTo(201);
        MvcResult fourth = attach(s.acc(), s, "p3.pdf", "application/pdf", PDF);
        assertThat(fourth.getResponse().getStatus()).isEqualTo(400);
        assertThat((String) read(fourth, "$.error.code")).isEqualTo("TOO_MANY_PROOFS");
        // the same payment id through another invoice does not work
        String otherInvoice = invoice(s.acc(), s.matter(), 5000);
        mvc.perform(as(multipart("/api/v1/billing/invoices/" + otherInvoice + "/payments/" + s.payment() + "/proofs")
                .file(new MockMultipartFile("file", "x.pdf", "application/pdf", PDF)), s.acc())).andExpect(status().isNotFound());
    }
    @Test
    void aReversedPaymentTakesNoMoreProof() throws Exception {
        Scene s = scene();
        jdbc.update("insert into payment_reversals (payment_id, reason, reversed_by) select id, 'Typed twice', recorded_by from payments where id = ?::uuid", s.payment());
        assertThat(attach(s.acc(), s, "slip.pdf", "application/pdf", PDF).getResponse().getStatus()).isEqualTo(404);
    }
    @Test
    void theReceiptTheClientSentBecomesTheProofWhenTheReportIsAccepted() throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String client = createClient(lawyer, name(), "Clm");
        String inv = invoice(acc, createMatter(lawyer, client, "Claim matter"), 50000);
        MvcResult pu = post(lawyer, "/api/v1/clients/" + client + "/portal-users", "{'email':'c-%s@client.rw','fullName':'Portal Person'}".formatted(UUID.randomUUID()));
        UUID uid = UUID.fromString(read(pu, "$.data.userId"));
        jdbc.update("update users set status = 'ACTIVE', password_hash = ? where id = ?", encoder.encode(PW), uid);
        String portal = token(users.findById(uid).orElseThrow());
        MvcResult made = mvc.perform(as(multipart("/api/v1/portal/invoices/" + inv + "/payment-claims")
                .file(new MockMultipartFile("receipt", "my-receipt.pdf", "application/pdf", PDF))
                .param("amount", "20000").param("method", "BANK_TRANSFER").param("reference", "BK-" + UUID.randomUUID())
                .param("paidOn", LocalDate.now().toString()), portal)).andReturn();
        String claim = read(made, "$.data.id");
        mvc.perform(as(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/portal-requests/payment-claims/" + claim + "/accept"), acc)).andExpect(status().isNoContent());
        mvc.perform(as(get("/api/v1/billing/invoices/" + inv), acc)).andExpect(jsonPath("$.data.payments[0].proofs[0].filename").value("my-receipt.pdf"));
    }
}
