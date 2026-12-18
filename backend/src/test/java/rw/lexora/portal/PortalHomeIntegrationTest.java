package rw.lexora.portal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import rw.lexora.identity.domain.User;
import rw.lexora.support.ApiTestBase;

/** The client's home screen shows what needs their attention, and only their own. */
class PortalHomeIntegrationTest extends ApiTestBase {
    private String name() { return "Ho" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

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

    @Test
    void aClientIsToldAboutEachPaymentAndSeesWhatTheyHavePaid() throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String c = createClient(lawyer, name(), "Pay");
        String portal = portalLogin(lawyer, c);
        String inv = read(postJson(acc, "/api/v1/billing/invoices",
                "{'clientId':'%s','taxRate':0,'items':[{'description':'Fee','quantity':1,'unitAmount':300000}]}".formatted(c)), "$.data.summary.id");
        mvc.perform(as(post("/api/v1/billing/invoices/" + inv + "/issue"), acc)).andExpect(status().isOk());
        mvc.perform(as(get("/api/v1/portal/home"), portal)).andExpect(jsonPath("$.data.paidTotal").value(0))
                .andExpect(jsonPath("$.data.lastPayment").doesNotExist());

        MvcResult paid = postJson(acc, "/api/v1/billing/invoices/" + inv + "/payments",
                "{'amount':100000,'method':'MOBILE_MONEY','reference':'MM-%s','paidOn':'%s','idempotencyKey':'k-%s'}".formatted(inv, java.time.LocalDate.now(), inv));
        org.junit.jupiter.api.Assertions.assertEquals(200, paid.getResponse().getStatus());

        // told in the portal: what was received and what is left
        mvc.perform(as(get("/api/v1/notifications"), portal)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].kind").value("PAYMENT_RECEIVED"))
                .andExpect(jsonPath("$.data.items[0].title").value(org.hamcrest.Matchers.containsString("100,000")))
                .andExpect(jsonPath("$.data.items[0].title").value(org.hamcrest.Matchers.containsString("Still to pay: RWF 200,000")));
        // the home screen shows what has been paid and the last payment; the invoice lists its payments
        mvc.perform(as(get("/api/v1/portal/home"), portal)).andExpect(jsonPath("$.data.paidTotal").value(100000))
                .andExpect(jsonPath("$.data.balanceDue").value(200000))
                .andExpect(jsonPath("$.data.lastPayment.amount").value(100000));
        mvc.perform(as(get("/api/v1/portal/invoices"), portal)).andExpect(jsonPath("$.data[0].paidAmount").value(100000))
                .andExpect(jsonPath("$.data[0].payments.length()").value(1))
                .andExpect(jsonPath("$.data[0].payments[0].amount").value(100000));

        // the rest paid: the client is told the invoice is fully paid
        postJson(acc, "/api/v1/billing/invoices/" + inv + "/payments",
                "{'amount':200000,'method':'CASH','paidOn':'%s','idempotencyKey':'k2-%s'}".formatted(java.time.LocalDate.now(), inv));
        mvc.perform(as(get("/api/v1/notifications"), portal))
                .andExpect(jsonPath("$.data.items[0].title").value(org.hamcrest.Matchers.containsString("fully paid")));
        // another client sees none of it
        String stranger = portalLogin(lawyer, createClient(lawyer, name(), "Str"));
        mvc.perform(as(get("/api/v1/portal/home"), stranger)).andExpect(jsonPath("$.data.paidTotal").value(0));
    }

    @Test
    void aNewClientSeesZeroesAndOnlyTheirOwnNumbersGrow() throws Exception {
        String lawyer = token(user("LAWYER"));
        String c = createClient(lawyer, name(), "Home");
        String other = createClient(lawyer, name(), "Other");
        String matter = createMatter(lawyer, c, "Home matter");
        String portal = portalLogin(lawyer, c);
        String otherPortal = portalLogin(lawyer, other);

        mvc.perform(as(get("/api/v1/portal/home"), portal)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unreadMessages").value(0))
                .andExpect(jsonPath("$.data.unpaidInvoices").value(0))
                .andExpect(jsonPath("$.data.balanceDue").value(0))
                .andExpect(jsonPath("$.data.activeMatters").value(1))
                .andExpect(jsonPath("$.data.nextAppointment").doesNotExist());

        postJson(lawyer, "/api/v1/clients/" + c + "/messages", "{'body':'Please send the lease'}");
        String inOneWeek = Instant.now().plus(7, ChronoUnit.DAYS).truncatedTo(ChronoUnit.MINUTES).toString();
        String id = read(postJson(portal, "/api/v1/portal/appointments",
                "{'preferredStart':'%s','durationMinutes':30,'topic':'Lease review'}".formatted(inOneWeek)), "$.data.id");

        mvc.perform(as(get("/api/v1/portal/home"), portal)).andExpect(jsonPath("$.data.unreadMessages").value(1))
                .andExpect(jsonPath("$.data.pendingAppointments").value(1))
                .andExpect(jsonPath("$.data.nextAppointment").doesNotExist());

        postJson(lawyer, "/api/v1/portal-requests/appointments/" + id + "/confirm", "{'location':'Kigali office'}");
        mvc.perform(as(get("/api/v1/portal/home"), portal)).andExpect(jsonPath("$.data.pendingAppointments").value(0))
                .andExpect(jsonPath("$.data.nextAppointment.topic").value("Lease review"))
                .andExpect(jsonPath("$.data.nextAppointment.location").value("Kigali office"));

        // another client sees none of it
        mvc.perform(as(get("/api/v1/portal/home"), otherPortal)).andExpect(jsonPath("$.data.unreadMessages").value(0))
                .andExpect(jsonPath("$.data.nextAppointment").doesNotExist());
        assertThat(matter).isNotBlank();
    }

    @Test
    void staffCannotOpenTheClientHome() throws Exception {
        mvc.perform(as(get("/api/v1/portal/home"), token(user("LAWYER")))).andExpect(status().isForbidden());
    }
}
