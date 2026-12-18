package rw.lexora.portal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;
import rw.lexora.notification.SmsSender;
import rw.lexora.support.ApiTestBase;

/** Reminder texts for a hearing, an invoice due soon and an overdue invoice: once each, daytime only, only if chosen. */
@TestPropertySource(properties = {"lexora.sms.client-alerts-enabled=true", "lexora.sms.client-daily-cap=10"})
@Import(ClientReminderIntegrationTest.Capture.class)
class ClientReminderIntegrationTest extends ApiTestBase {
    static final List<String[]> SENT = new CopyOnWriteArrayList<>();

    @TestConfiguration
    static class Capture {
        @Bean @Primary
        SmsSender capturingSms() { return (phone, text) -> SENT.add(new String[] {phone, text}); }
    }

    @Autowired ClientSmsService sms;
    @Autowired ClientReminderService reminders;

    @AfterEach
    void reset() { sms.useClock(Clock.system(ClientSmsService.KIGALI)); }

    private void at(String isoUtc) { sms.useClock(Clock.fixed(Instant.parse(isoUtc), ClientSmsService.KIGALI)); }

    private List<String> to(String local) {
        return SENT.stream().filter(s -> s[0].endsWith(local.substring(1))).map(s -> s[1]).toList();
    }

    private MvcResult postJson(String token, String path, String body) throws Exception {
        return mvc.perform(as(post(path), token).contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn();
    }

    private record Client(String id, UUID userId, String token, String phone) {}

    private Client client(String lawyer) throws Exception {
        String c = createClient(lawyer, "Rm" + UUID.randomUUID().toString().replace("-", "").substring(0, 10), "Sms");
        MvcResult r = postJson(lawyer, "/api/v1/clients/" + c + "/portal-users", "{'email':'r-%s@client.rw','fullName':'Portal Person'}".formatted(UUID.randomUUID()));
        UUID uid = UUID.fromString(read(r, "$.data.userId"));
        jdbc.update("update users set status = 'ACTIVE', password_hash = ? where id = ?", encoder.encode(PW), uid);
        String phone = "07" + (10_000_000 + (int) (Math.random() * 89_000_000));
        return new Client(c, uid, token(users.findById(uid).orElseThrow()), phone);
    }

    private void confirmPhone(Client cl, boolean appointments, boolean invoices) throws Exception {
        mvc.perform(as(post("/api/v1/portal/sms/phone"), cl.token()).contentType(MediaType.APPLICATION_JSON).content(json("{'phone':'%s'}".formatted(cl.phone())))).andExpect(status().isNoContent());
        String text = null;
        for (int i = 0; i < 50 && text == null; i++) { Thread.sleep(100); text = to(cl.phone()).stream().findFirst().orElse(null); }
        Matcher m = Pattern.compile("code is (\\d{6})").matcher(text);
        assertThat(m.find()).isTrue();
        mvc.perform(as(post("/api/v1/portal/sms/phone/confirm"), cl.token()).contentType(MediaType.APPLICATION_JSON).content(json("{'code':'%s'}".formatted(m.group(1))))).andExpect(status().isNoContent());
        mvc.perform(as(put("/api/v1/portal/sms/preferences"), cl.token()).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'messages':false,'documents':false,'appointments':%s,'invoices':%s}".formatted(appointments, invoices)))).andExpect(status().isNoContent());
        SENT.clear();
    }

    private void hearing(Client cl, String createdBy) {
        jdbc.update("insert into calendar_events (event_type, title, client_id, starts_at, created_by) values ('HEARING', 'h', ?::uuid, now() + interval '5 hours', ?)",
                cl.id(), UUID.fromString(createdBy));
    }

    private void invoice(Client cl, String matterId, String createdBy, String due) {
        jdbc.update("insert into invoices (matter_id, client_id, status, total, issued_on, due_date, created_by) values (?::uuid, ?::uuid, 'ISSUED', 1000, date '2026-12-01', date '" + due + "', ?)",
                matterId, cl.id(), UUID.fromString(createdBy));
    }

    /** Due in two days, then changed by the given SQL; returns nothing, the test counts the texts. */
    private void dueSoonThen(Client cl, String matter, String createdBy, String change) {
        invoice(cl, matter, createdBy, "2026-12-18");
        jdbc.update("update invoices set " + change + " where client_id = ?::uuid", cl.id());
    }

    @Test
    void remindsOnceForAHearingAnInvoiceDueSoonAndAnOverdueInvoice() throws Exception {
        at("2026-12-16T08:00:00Z"); // 10:00 in Kigali
        var lawyer = user("LAWYER");
        String lt = token(lawyer);
        Client cl = client(lt);
        confirmPhone(cl, true, true);
        String matter = createMatter(lt, cl.id(), "Reminder matter");
        hearing(cl, lawyer.getId().toString());
        invoice(cl, matter, lawyer.getId().toString(), "2026-12-18");
        invoice(cl, matter, lawyer.getId().toString(), "2026-12-10");
        invoice(cl, matter, lawyer.getId().toString(), "2026-12-30"); // not due soon
        invoice(cl, matter, lawyer.getId().toString(), "2026-11-01"); // overdue too long ago

        reminders.runOnce();
        Thread.sleep(300);
        List<String> got = to(cl.phone());
        assertThat(got).hasSize(3);
        assertThat(got).anyMatch(t -> t.contains("hearing")).anyMatch(t -> t.contains("due within 3 days")).anyMatch(t -> t.contains("overdue"));
        assertThat(got).allMatch(t -> t.contains("STOP"));

        reminders.runOnce();
        assertThat(to(cl.phone())).hasSize(3); // never twice
    }

    @Test
    void nothingAtNightOrWithoutTheGroupSwitchedOn() throws Exception {
        at("2026-12-16T08:00:00Z");
        var lawyer = user("LAWYER");
        String lt = token(lawyer);
        Client cl = client(lt);
        confirmPhone(cl, false, true); // invoices only
        hearing(cl, lawyer.getId().toString());
        reminders.runOnce();
        assertThat(to(cl.phone())).isEmpty(); // appointments are off, so no hearing text

        UUID hearingId = jdbc.queryForObject("select id from calendar_events where client_id = ?::uuid", UUID.class, cl.id());
        assertThat(jdbc.queryForObject("select count(*) from client_reminders where ref_id = ?", Integer.class, hearingId)).isEqualTo(1); // handled, not retried

        String matter = createMatter(lt, cl.id(), "Night matter");
        invoice(cl, matter, lawyer.getId().toString(), "2026-12-18");
        at("2026-12-16T20:30:00Z"); // 22:30
        reminders.runOnce();
        assertThat(to(cl.phone())).isEmpty();

        at("2026-12-17T05:30:00Z"); // 07:30 next day: due_date 18th is still within 3 days
        reminders.runOnce();
        Thread.sleep(300);
        assertThat(to(cl.phone())).hasSize(1);
    }
    @Test
    void anInvoiceSettledByACreditNoteOrWithheldTaxIsNotChasedButAPartlyPaidOneIs() throws Exception {
        at("2026-12-16T08:00:00Z");
        var lawyer = user("LAWYER");
        String lt = token(lawyer);
        Client credited = client(lt);
        confirmPhone(credited, false, true);
        dueSoonThen(credited, createMatter(lt, credited.id(), "Credited matter"), lawyer.getId().toString(), "credited_amount = 400, withheld_amount = 600");
        Client partly = client(lt);
        confirmPhone(partly, false, true);
        dueSoonThen(partly, createMatter(lt, partly.id(), "Partly matter"), lawyer.getId().toString(), "paid_amount = 400, status = 'PARTIALLY_PAID'");
        reminders.runOnce();
        Thread.sleep(300);
        assertThat(to(credited.phone())).isEmpty();
        assertThat(to(partly.phone())).hasSize(1);
    }
    @Test
    void aClientWhoReportedAPaymentIsNotChasedUntilTheFirmAnswers() throws Exception {
        at("2026-12-16T08:00:00Z");
        var lawyer = user("LAWYER");
        String lt = token(lawyer);
        Client cl = client(lt);
        confirmPhone(cl, false, true);
        dueSoonThen(cl, createMatter(lt, cl.id(), "Reported matter"), lawyer.getId().toString(), "total = 1000");
        jdbc.update("""
                insert into payment_claims (invoice_id, client_id, amount, method, paid_on, receipt_name, receipt_type, receipt_size, receipt_sha256, storage_key, created_by)
                select id, client_id, 500, 'BANK_TRANSFER', date '2026-12-15', 'r.pdf', 'application/pdf', 4, 'x', 'k-' || gen_random_uuid(), ?
                from invoices where client_id = ?::uuid
                """, cl.userId(), cl.id());
        reminders.runOnce();
        Thread.sleep(300);
        assertThat(to(cl.phone())).isEmpty();
        // the firm rejects the report: the invoice is still owed, so the reminder goes out on the next run
        jdbc.update("update payment_claims set status = 'REJECTED', reject_reason = 'Not received', decided_at = now(), decided_by = ? where client_id = ?::uuid", cl.userId(), cl.id());
        reminders.runOnce();
        Thread.sleep(300);
        assertThat(to(cl.phone())).hasSize(1);
    }
    @Test
    void aFullyPaidInvoiceIsNotChased() throws Exception {
        at("2026-12-16T08:00:00Z");
        var lawyer = user("LAWYER");
        String lt = token(lawyer);
        Client cl = client(lt);
        confirmPhone(cl, false, true);
        dueSoonThen(cl, createMatter(lt, cl.id(), "Paid matter"), lawyer.getId().toString(), "paid_amount = total, status = 'PAID'");
        reminders.runOnce();
        Thread.sleep(300);
        assertThat(to(cl.phone())).isEmpty();
    }
}
