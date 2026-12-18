package rw.lexora.portal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import rw.lexora.identity.domain.User;
import rw.lexora.support.ApiTestBase;

/** "I have paid": a claim with a receipt changes nothing until finance accepts it, and then the real payment is recorded. */
class PaymentClaimIntegrationTest extends ApiTestBase {
    static final byte[] PDF = "%PDF-1.4\n1 0 obj<<>>endobj\ntrailer<<>>\n%%EOF".getBytes(StandardCharsets.US_ASCII);

    private String name() { return "Pc" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private MvcResult postJson(String token, String path, String body) throws Exception {
        return mvc.perform(as(post(path), token).contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn();
    }

    private String portalLogin(String staff, String clientId) throws Exception {
        MvcResult r = postJson(staff, "/api/v1/clients/" + clientId + "/portal-users", "{'email':'c-%s@client.rw','fullName':'Portal Person'}".formatted(UUID.randomUUID()));
        UUID uid = UUID.fromString(read(r, "$.data.userId"));
        jdbc.update("update users set status = 'ACTIVE', password_hash = ? where id = ?", encoder.encode(PW), uid);
        User u = users.findById(uid).orElseThrow();
        return token(u);
    }

    private String issued(String acc, String matter, long amount) throws Exception {
        String id = read(postJson(acc, "/api/v1/billing/invoices", "{'matterId':'%s','items':[{'description':'Fee','quantity':1,'unitAmount':%d}]}".formatted(matter, amount)), "$.data.summary.id");
        postJson(acc, "/api/v1/billing/invoices/" + id + "/issue", "{}");
        return id;
    }

    private MvcResult claim(String token, String invoice, long amount, String method, String reference, LocalDate paidOn) throws Exception {
        return mvc.perform(as(multipart("/api/v1/portal/invoices/" + invoice + "/payment-claims")
                .file(new MockMultipartFile("receipt", "receipt.pdf", "application/pdf", PDF))
                .param("amount", String.valueOf(amount)).param("method", method).param("reference", reference).param("paidOn", paidOn.toString()), token)).andReturn();
    }

    @Test
    void financeIsToldOfAClaimAndTheClientSeesItWaitingThenPaid() throws Exception {
        User accountant = user("ACCOUNTANT");
        String acc = token(accountant);
        User otherLawyer = user("LAWYER");
        String lawyer = token(user("LAWYER"));
        String c = createClient(lawyer, name(), "Wait");
        String inv = issued(acc, createMatter(lawyer, c, "Waiting matter"), 100000);
        String portal = portalLogin(lawyer, c);

        MvcResult made = claim(portal, inv, 40000, "BANK_TRANSFER", "BK-77", LocalDate.now());
        assertThat(made.getResponse().getStatus()).isEqualTo(201);
        String id = read(made, "$.data.id");

        // the accountant (who may confirm payments) is told; a lawyer, who may not, is not
        mvc.perform(as(get("/api/v1/notifications"), acc)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].kind").value("PAYMENT_CLAIM_SUBMITTED"))
                .andExpect(jsonPath("$.data.items[0].link").value("/portal-requests"))
                .andExpect(jsonPath("$.data.items[0].title").value(org.hamcrest.Matchers.containsString("40,000")));
        assertThat(jdbc.queryForObject("select count(*) from notifications where user_id = ? and kind = 'PAYMENT_CLAIM_SUBMITTED'",
                Integer.class, otherLawyer.getId())).isZero();

        // the client's home shows a payment waiting for the firm, and nothing paid yet
        mvc.perform(as(get("/api/v1/portal/home"), portal)).andExpect(jsonPath("$.data.waitingPayments").value(1))
                .andExpect(jsonPath("$.data.waitingPaymentAmount").value(40000)).andExpect(jsonPath("$.data.paidTotal").value(0));

        // once the accountant accepts, it is a real payment: it shows as paid and nothing is waiting
        mvc.perform(as(post("/api/v1/portal-requests/payment-claims/" + id + "/accept"), acc)).andExpect(status().isNoContent());
        mvc.perform(as(get("/api/v1/portal/home"), portal)).andExpect(jsonPath("$.data.waitingPayments").value(0))
                .andExpect(jsonPath("$.data.paidTotal").value(40000)).andExpect(jsonPath("$.data.balanceDue").value(60000))
                .andExpect(jsonPath("$.data.lastPayment.amount").value(40000));
    }

    @Test
    void staffAndClientSeeTheSamePaidAndStillToPayWithCreditsWithholdingAndRefunds() throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String c = createClient(lawyer, name(), "Same");
        String inv = issued(acc, createMatter(lawyer, c, "Same matter"), 100000);
        String portal = portalLogin(lawyer, c);
        jdbc.update("update invoices set paid_amount = 80000, refunded_amount = 10000, credited_amount = 10000, withheld_amount = 5000, status = 'PARTIALLY_PAID' where id = ?::uuid", inv);

        mvc.perform(as(get("/api/v1/billing/invoices/" + inv), acc)).andExpect(jsonPath("$.data.summary.balance").value(15000));
        mvc.perform(as(get("/api/v1/portal/invoices"), portal)).andExpect(jsonPath("$.data[0].balance").value(15000))
                .andExpect(jsonPath("$.data[0].paidAmount").value(80000)).andExpect(jsonPath("$.data[0].refundedAmount").value(10000))
                .andExpect(jsonPath("$.data[0].creditedAmount").value(10000)).andExpect(jsonPath("$.data[0].withheldAmount").value(5000));
        // the home screen: still to pay matches the invoice, and paid so far is the cash the firm kept (paid less refunded)
        mvc.perform(as(get("/api/v1/portal/home"), portal)).andExpect(jsonPath("$.data.balanceDue").value(15000))
                .andExpect(jsonPath("$.data.paidTotal").value(70000));
    }

    @Test
    void aClaimWaitsForFinanceAndOnlyAcceptingRecordsThePayment() throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String c = createClient(lawyer, name(), "Claim");
        String inv = issued(acc, createMatter(lawyer, c, "Claim matter"), 50000);
        String portal = portalLogin(lawyer, c);

        MvcResult made = claim(portal, inv, 30000, "MOBILE_MONEY", "MM-1001", LocalDate.now());
        assertThat(made.getResponse().getStatus()).isEqualTo(201);
        String id = read(made, "$.data.id");
        assertThat(jdbc.queryForObject("select paid_amount from invoices where id = ?::uuid", Long.class, inv)).isZero(); // a claim is not a payment

        mvc.perform(as(get("/api/v1/portal/payment-claims"), portal)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].status").value("WAITING")).andExpect(jsonPath("$.data[0].invoiceNumber").exists());
        mvc.perform(as(get("/api/v1/portal/payment-claims/" + id + "/receipt"), portal)).andExpect(status().isOk());

        // a second open claim on the same invoice is refused
        assertThat(claim(portal, inv, 1000, "BANK_TRANSFER", "B-2", LocalDate.now()).getResponse().getStatus()).isEqualTo(409);

        // a lawyer without finance rights cannot see or decide it; finance sees it with its receipt
        mvc.perform(as(get("/api/v1/portal-requests/payment-claims"), lawyer)).andExpect(status().isForbidden());
        mvc.perform(as(post("/api/v1/portal-requests/payment-claims/" + id + "/accept"), lawyer)).andExpect(status().isForbidden());
        mvc.perform(as(get("/api/v1/portal-requests/payment-claims"), acc)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.id=='%s')].clientName".formatted(id)).isNotEmpty());
        mvc.perform(as(get("/api/v1/portal-requests/payment-claims/" + id + "/receipt"), acc)).andExpect(status().isOk());

        mvc.perform(as(post("/api/v1/portal-requests/payment-claims/" + id + "/accept"), acc).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'amount':29500}"))).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("select paid_amount from invoices where id = ?::uuid", Long.class, inv)).isEqualTo(29500L);
        assertThat(jdbc.queryForObject("select method from payments where invoice_id = ?::uuid", String.class, inv)).isEqualTo("MOBILE_MONEY");
        mvc.perform(as(get("/api/v1/portal/payment-claims"), portal)).andExpect(jsonPath("$.data[0].status").value("ACCEPTED"));
        // deciding twice is refused and does not record a second payment
        mvc.perform(as(post("/api/v1/portal-requests/payment-claims/" + id + "/accept"), acc)).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("select count(*) from payments where invoice_id = ?::uuid", Integer.class, inv)).isEqualTo(1);
    }

    @Test
    void rejectingNeedsAReasonLeavesTheInvoiceAloneAndLetsTheClientTryAgain() throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String c = createClient(lawyer, name(), "Reject");
        String inv = issued(acc, createMatter(lawyer, c, "Reject matter"), 20000);
        String portal = portalLogin(lawyer, c);
        String id = read(claim(portal, inv, 20000, "CASH_DEPOSIT", "", LocalDate.now()), "$.data.id");

        mvc.perform(as(post("/api/v1/portal-requests/payment-claims/" + id + "/reject"), acc).contentType(MediaType.APPLICATION_JSON).content(json("{'reason':' '}")))
                .andExpect(status().isBadRequest());
        mvc.perform(as(post("/api/v1/portal-requests/payment-claims/" + id + "/reject"), acc).contentType(MediaType.APPLICATION_JSON).content(json("{'reason':'No such deposit'}")))
                .andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("select paid_amount from invoices where id = ?::uuid", Long.class, inv)).isZero();
        mvc.perform(as(get("/api/v1/portal/payment-claims"), portal)).andExpect(jsonPath("$.data[0].status").value("REJECTED"))
                .andExpect(jsonPath("$.data[0].rejectReason").value("No such deposit"));
        assertThat(claim(portal, inv, 20000, "BANK_TRANSFER", "REAL-1", LocalDate.now()).getResponse().getStatus()).isEqualTo(201);
    }

    @Test
    void theChecksOnWhatAClientCanClaimAndWhoseInvoiceItIs() throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String c = createClient(lawyer, name(), "Checks");
        String inv = issued(acc, createMatter(lawyer, c, "Checks matter"), 10000);
        String other = issued(acc, createMatter(lawyer, createClient(lawyer, name(), "Other"), "Other matter"), 10000);
        String draft = read(postJson(acc, "/api/v1/billing/invoices", "{'matterId':'%s','items':[{'description':'D','quantity':1,'unitAmount':5}]}".formatted(createMatter(lawyer, c, "Draft matter"))), "$.data.summary.id");
        String portal = portalLogin(lawyer, c);

        assertThat(claim(portal, inv, 10001, "BANK_TRANSFER", "x", LocalDate.now()).getResponse().getStatus()).isEqualTo(400); // more than the balance
        assertThat(claim(portal, inv, 0, "BANK_TRANSFER", "x", LocalDate.now()).getResponse().getStatus()).isEqualTo(400);
        assertThat(claim(portal, inv, 100, "BITCOIN", "x", LocalDate.now()).getResponse().getStatus()).isEqualTo(400);
        assertThat(claim(portal, inv, 100, "BANK_TRANSFER", "x", LocalDate.now().plusDays(2)).getResponse().getStatus()).isEqualTo(400);
        assertThat(claim(portal, other, 100, "BANK_TRANSFER", "x", LocalDate.now()).getResponse().getStatus()).isEqualTo(404); // someone else's invoice
        assertThat(claim(portal, draft, 1, "BANK_TRANSFER", "x", LocalDate.now()).getResponse().getStatus()).isEqualTo(400); // not issued
        // a receipt that is not an allowed file type is refused
        MvcResult bad = mvc.perform(as(multipart("/api/v1/portal/invoices/" + inv + "/payment-claims")
                .file(new MockMultipartFile("receipt", "r.exe", "application/octet-stream", new byte[]{1, 2, 3}))
                .param("amount", "100").param("method", "BANK_TRANSFER").param("paidOn", LocalDate.now().toString()), portal)).andReturn();
        assertThat(bad.getResponse().getStatus()).isBetween(400, 499);
        assertThat(jdbc.queryForObject("select count(*) from payment_claims where client_id = ?::uuid", Integer.class, c)).isZero();
    }

    @Test
    void aReferenceUsedBeforeIsFlaggedAndAClientSeesOnlyTheirOwnClaims() throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String c1 = createClient(lawyer, name(), "One");
        String c2 = createClient(lawyer, name(), "Two");
        String i1 = issued(acc, createMatter(lawyer, c1, "M1"), 10000);
        String i2 = issued(acc, createMatter(lawyer, c2, "M2"), 10000);
        String p1 = portalLogin(lawyer, c1);
        String p2 = portalLogin(lawyer, c2);
        String ref = "SAME-" + UUID.randomUUID().toString().substring(0, 8);
        claim(p1, i1, 100, "BANK_TRANSFER", ref, LocalDate.now());
        String second = read(claim(p2, i2, 100, "BANK_TRANSFER", ref, LocalDate.now()), "$.data.id");

        mvc.perform(as(get("/api/v1/portal-requests/payment-claims"), acc))
                .andExpect(jsonPath("$.data[?(@.id=='%s')].duplicateReference".formatted(second)).value(org.hamcrest.Matchers.contains(true)));
        mvc.perform(as(get("/api/v1/portal/payment-claims"), p1)).andExpect(jsonPath("$.data.length()").value(1));
        mvc.perform(as(get("/api/v1/portal/payment-claims/" + second + "/receipt"), p1)).andExpect(status().isNotFound());
    }
}
