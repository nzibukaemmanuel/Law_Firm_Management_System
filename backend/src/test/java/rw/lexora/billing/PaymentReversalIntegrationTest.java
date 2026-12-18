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

/** A payment keyed in by mistake is reversed, never edited: it stops counting, with who, when and why on record. */
class PaymentReversalIntegrationTest extends ApiTestBase {
    private String name() { return "Rv" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private MvcResult post(String token, String path, String body) throws Exception {
        return mvc.perform(as(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path), token)
                .contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn();
    }

    private record Scene(String lawyer, String acc, String portal, String invoice) {}

    /** An issued invoice of 100,000 for a new client who has a portal login. */
    private Scene scene() throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String c = createClient(lawyer, name(), "Rev");
        String matter = createMatter(lawyer, c, "Reversal matter");
        String inv = read(post(acc, "/api/v1/billing/invoices", "{'matterId':'%s','items':[{'description':'Fee','quantity':1,'unitAmount':100000}]}".formatted(matter)), "$.data.summary.id");
        post(acc, "/api/v1/billing/invoices/" + inv + "/issue", "{}");
        MvcResult r = post(lawyer, "/api/v1/clients/" + c + "/portal-users", "{'email':'c-%s@client.rw','fullName':'Portal Person'}".formatted(UUID.randomUUID()));
        UUID uid = UUID.fromString(read(r, "$.data.userId"));
        jdbc.update("update users set status = 'ACTIVE', password_hash = ? where id = ?", encoder.encode(PW), uid);
        return new Scene(lawyer, acc, token(users.findById(uid).orElseThrow()), inv);
    }

    /** Records a payment and returns its id. */
    private String pay(Scene s, long amount) throws Exception {
        MvcResult r = post(s.acc(), "/api/v1/billing/invoices/" + s.invoice() + "/payments",
                "{'amount':%d,'method':'BANK_TRANSFER','reference':'BK-%s','paidOn':'%s','idempotencyKey':'%s'}".formatted(amount, UUID.randomUUID(), LocalDate.now(), UUID.randomUUID()));
        Assertions.assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        java.util.List<String> ids = com.jayway.jsonpath.JsonPath.read(r.getResponse().getContentAsString(), "$.data.payments[*].id");
        return ids.get(ids.size() - 1);
    }

    private MvcResult reverse(String token, Scene s, String payment, String reason) throws Exception {
        return post(token, "/api/v1/billing/invoices/" + s.invoice() + "/payments/" + payment + "/reverse", "{'reason':'%s'}".formatted(reason));
    }

    private void approve(MvcResult pending) throws Exception {
        MvcResult a = post(token(user("ADMINISTRATOR")), "/api/v1/approvals/" + read(pending, "$.data.approval.id") + "/approve", "{}");
        Assertions.assertEquals(200, a.getResponse().getStatus(), a.getResponse().getContentAsString());
    }
}
