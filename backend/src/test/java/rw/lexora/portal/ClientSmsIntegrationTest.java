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

/** Texts to clients: only after the client confirms their phone, only for groups they chose, never at night, capped, and STOP works. */
@TestPropertySource(properties = {"lexora.sms.client-alerts-enabled=true", "lexora.sms.inbound-secret=s3cret", "lexora.sms.client-daily-cap=3"})
@Import(ClientSmsIntegrationTest.Capture.class)
class ClientSmsIntegrationTest extends ApiTestBase {
    record Sms(String phone, String text) {}

    static final List<Sms> SENT = new CopyOnWriteArrayList<>();

    @TestConfiguration
    static class Capture {
        @Bean @Primary
        SmsSender capturingSms() { return (phone, text) -> SENT.add(new Sms(phone, text)); }
    }

    @Autowired ClientSmsService sms;

    @AfterEach
    void reset() { sms.useClock(Clock.system(ClientSmsService.KIGALI)); }

    private void at(String isoUtc) { sms.useClock(Clock.fixed(Instant.parse(isoUtc), ClientSmsService.KIGALI)); }

    private String name() { return "Sm" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private MvcResult postJson(String token, String path, String body) throws Exception {
        return mvc.perform(as(post(path), token).contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn();
    }

    private record Client(String id, String token, String phone) {}

    /** A client with an active portal login; the phone is random so tests never share a number. */
    private Client client(String lawyer) throws Exception {
        String c = createClient(lawyer, name(), "Sms");
        MvcResult r = postJson(lawyer, "/api/v1/clients/" + c + "/portal-users", "{'email':'c-%s@client.rw','fullName':'Portal Person'}".formatted(UUID.randomUUID()));
        UUID uid = UUID.fromString(read(r, "$.data.userId"));
        jdbc.update("update users set status = 'ACTIVE', password_hash = ? where id = ?", encoder.encode(PW), uid);
        String phone = "07" + (10_000_000 + (int) (Math.random() * 89_000_000));
        return new Client(c, token(users.findById(uid).orElseThrow()), phone);
    }

    private static String e164(String local) { return "+250" + local.substring(1); }

    private List<Sms> to(String local) { return SENT.stream().filter(s -> s.phone().equals(e164(local)) || s.phone().equals(local)).toList(); }

    private List<Sms> waitFor(String local, int n) throws Exception {
        for (int i = 0; i < 50 && to(local).size() < n; i++) Thread.sleep(100);
        return to(local);
    }

    /** Asks for the code, reads it from the text that "arrived", and confirms. */
    private void confirmPhone(Client cl) throws Exception {
        mvc.perform(as(post("/api/v1/portal/sms/phone"), cl.token()).contentType(MediaType.APPLICATION_JSON).content(json("{'phone':'%s'}".formatted(cl.phone())))).andExpect(status().isNoContent());
        Matcher m = Pattern.compile("code is (\\d{6})").matcher(waitFor(cl.phone(), 1).get(0).text());
        assertThat(m.find()).isTrue();
        mvc.perform(as(post("/api/v1/portal/sms/phone/confirm"), cl.token()).contentType(MediaType.APPLICATION_JSON).content(json("{'code':'%s'}".formatted(m.group(1))))).andExpect(status().isNoContent());
    }

    private void groups(Client cl, boolean messages) throws Exception {
        mvc.perform(as(put("/api/v1/portal/sms/preferences"), cl.token()).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'messages':%s,'documents':false,'appointments':false,'invoices':false}".formatted(messages)))).andExpect(status().isNoContent());
    }

    private void message(String lawyer, Client cl, String text) throws Exception {
        postJson(lawyer, "/api/v1/clients/" + cl.id() + "/messages", "{'body':'%s'}".formatted(text));
    }

    @Test
    void confirmingThePhoneThenAMessageTextsTheClientWithNoDetail() throws Exception {
        at("2026-12-16T08:00:00Z"); // 10:00 in Kigali
        String lawyer = token(user("LAWYER"));
        Client cl = client(lawyer);
        message(lawyer, cl, "before the phone is confirmed");
        Thread.sleep(500);
        assertThat(to(cl.phone())).isEmpty(); // nothing without a confirmed phone

        mvc.perform(as(post("/api/v1/portal/sms/phone"), cl.token()).contentType(MediaType.APPLICATION_JSON).content(json("{'phone':'12345'}"))).andExpect(status().isBadRequest());
        mvc.perform(as(post("/api/v1/portal/sms/phone/confirm"), cl.token()).contentType(MediaType.APPLICATION_JSON).content(json("{'code':'000000'}"))).andExpect(status().isBadRequest());
        mvc.perform(as(post("/api/v1/portal/sms/phone"), cl.token()).contentType(MediaType.APPLICATION_JSON).content(json("{'phone':'%s'}".formatted(cl.phone())))).andExpect(status().isNoContent());
        mvc.perform(as(post("/api/v1/portal/sms/phone/confirm"), cl.token()).contentType(MediaType.APPLICATION_JSON).content(json("{'code':'000000'}"))).andExpect(status().isBadRequest());
        SENT.removeIf(s -> s.phone().equals(e164(cl.phone())));
        jdbc.update("delete from phone_confirmations");
        confirmPhone(cl);
        mvc.perform(as(get("/api/v1/portal/sms"), cl.token())).andExpect(jsonPath("$.data.confirmed").value(true)).andExpect(jsonPath("$.data.phone").value(org.hamcrest.Matchers.containsString("***")));

        SENT.removeIf(s -> s.phone().equals(e164(cl.phone())));
        message(lawyer, cl, "no group chosen yet");
        Thread.sleep(500);
        assertThat(to(cl.phone())).isEmpty(); // confirmed but no group switched on

        groups(cl, true);
        message(lawyer, cl, "Your settlement is 4,000,000 RWF");
        List<Sms> got = waitFor(cl.phone(), 1);
        assertThat(got).hasSize(1);
        assertThat(got.get(0).text()).contains("STOP").doesNotContain("settlement").doesNotContain("4,000,000");
    }

    @Test
    void anAlertAtNightIsHeldUntilMorningAndSentOnce() throws Exception {
        String lawyer = token(user("LAWYER"));
        Client cl = client(lawyer);
        at("2026-12-16T08:00:00Z");
        confirmPhone(cl);
        groups(cl, true);
        SENT.removeIf(s -> s.phone().equals(e164(cl.phone())));

        at("2026-12-16T20:30:00Z"); // 22:30 in Kigali
        message(lawyer, cl, "one");
        message(lawyer, cl, "two");
        Thread.sleep(500);
        assertThat(to(cl.phone())).isEmpty();
        assertThat(jdbc.queryForObject("select count(*) from sms_held h join client_users cu on cu.user_id = h.user_id where cu.client_id = ?::uuid", Integer.class, cl.id())).isEqualTo(1);

        at("2026-12-17T05:30:00Z"); // 07:30
        sms.releaseHeld();
        assertThat(waitFor(cl.phone(), 1)).hasSize(1);
    }

    @Test
    void aClientIsNotTextedMoreThanTheDailyCap() throws Exception {
        at("2026-12-16T08:00:00Z");
        String lawyer = token(user("LAWYER"));
        Client cl = client(lawyer);
        confirmPhone(cl); // the code text does not count towards the client's cap
        groups(cl, true);
        SENT.removeIf(s -> s.phone().equals(e164(cl.phone())));
        for (int i = 0; i < 5; i++) { message(lawyer, cl, "m" + i); Thread.sleep(150); }
        Thread.sleep(800);
        assertThat(to(cl.phone())).hasSize(3);
        assertThat(jdbc.queryForObject("select count(*) from sms_log where status = 'CAPPED'", Integer.class)).isGreaterThanOrEqualTo(2);
    }

    @Test
    void replyingStopSwitchesTextsOffAndAWrongKeyIsRefused() throws Exception {
        at("2026-12-16T08:00:00Z");
        String lawyer = token(user("LAWYER"));
        Client cl = client(lawyer);
        confirmPhone(cl);
        groups(cl, true);
        SENT.removeIf(s -> s.phone().equals(e164(cl.phone())));

        mvc.perform(post("/api/v1/sms/inbound").param("key", "wrong").param("from", e164(cl.phone())).param("text", "STOP")).andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/sms/inbound").param("key", "s3cret").param("from", e164(cl.phone())).param("text", "stop")).andExpect(status().isNoContent());
        mvc.perform(as(get("/api/v1/portal/sms"), cl.token())).andExpect(jsonPath("$.data.stopped").value(true)).andExpect(jsonPath("$.data.groups.messages").value(false));
        message(lawyer, cl, "after stop");
        Thread.sleep(600);
        assertThat(to(cl.phone())).isEmpty();
        mvc.perform(as(put("/api/v1/portal/sms/preferences"), cl.token()).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'messages':true,'documents':false,'appointments':false,'invoices':false}"))).andExpect(status().isBadRequest());
    }

    @Test
    void onlyAdministratorsSeeTheCounts() throws Exception {
        mvc.perform(as(get("/api/v1/admin/sms"), token(user("LAWYER")))).andExpect(status().isForbidden());
        mvc.perform(as(get("/api/v1/admin/sms"), token(user("ADMINISTRATOR")))).andExpect(status().isOk()).andExpect(jsonPath("$.data.enabled").value(true));
    }
}
