package rw.lexora.portal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import rw.lexora.identity.auth.CapturingMessageSender;
import rw.lexora.identity.auth.CapturingMessageSender.Message;
import rw.lexora.support.ApiTestBase;

/** A portal client is emailed a short, generic alert, only for the groups they want, and never with any detail. */
class ClientAlertIntegrationTest extends ApiTestBase {
    @Autowired CapturingMessageSender mail;

    private String name() { return "Al" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private MvcResult postJson(String token, String path, String body) throws Exception {
        return mvc.perform(as(post(path), token).contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn();
    }

    private record Portal(String email, String token) {}

    private Portal portal(String staff, String clientId, boolean active) throws Exception {
        String email = "c-%s@client.rw".formatted(UUID.randomUUID());
        MvcResult r = postJson(staff, "/api/v1/clients/" + clientId + "/portal-users", "{'email':'%s','fullName':'Portal Person'}".formatted(email));
        UUID uid = UUID.fromString(read(r, "$.data.userId"));
        if (active) jdbc.update("update users set status = 'ACTIVE', password_hash = ? where id = ?", encoder.encode(PW), uid);
        return new Portal(email, active ? token(users.findById(uid).orElseThrow()) : null);
    }

    private List<Message> waitFor(String email, int count) throws Exception {
        for (int i = 0; i < 50 && alerts(email).size() < count; i++) Thread.sleep(100);
        return alerts(email);
    }

    /** Only the alerts, not the invitation email every portal user also gets. */
    private List<Message> alerts(String email) {
        return mail.to(email).stream().filter(m -> m.subject().startsWith("LEXORA:")).toList();
    }

    private void message(String staff, String clientId, String text) throws Exception {
        postJson(staff, "/api/v1/clients/" + clientId + "/messages", "{'body':'%s'}".formatted(text));
    }

    @Test
    void aMessageFromTheFirmEmailsTheClientWithNoDetailAndTheEmailLinksToThePortal() throws Exception {
        String lawyer = token(user("LAWYER"));
        String c = createClient(lawyer, name(), "Mail");
        Portal p = portal(lawyer, c, true);
        message(lawyer, c, "Your settlement figure is 4,000,000 RWF");

        List<Message> got = waitFor(p.email(), 1);
        assertThat(got).hasSize(1);
        assertThat(got.get(0).subject()).contains("new message");
        assertThat(got.get(0).body()).contains("/portal").doesNotContain("settlement").doesNotContain("4,000,000");
    }

    @Test
    void aGroupTheClientSwitchedOffSendsNothingAndTheLanguageIsKept() throws Exception {
        String lawyer = token(user("LAWYER"));
        String c = createClient(lawyer, name(), "Off");
        Portal p = portal(lawyer, c, true);
        mvc.perform(as(get("/api/v1/portal/alert-preferences"), p.token())).andExpect(status().isOk()).andExpect(jsonPath("$.data.messages").value(true));
        mvc.perform(as(put("/api/v1/portal/alert-preferences"), p.token()).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'messages':false,'documents':true,'appointments':true,'invoices':true,'language':'fr'}"))).andExpect(status().isOk());
        message(lawyer, c, "hello");
        Thread.sleep(800);
        assertThat(alerts(p.email())).isEmpty();

        mvc.perform(as(put("/api/v1/portal/alert-preferences"), p.token()).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'messages':true,'documents':true,'appointments':true,'invoices':true,'language':'fr'}"))).andExpect(status().isOk());
        message(lawyer, c, "hello again");
        assertThat(waitFor(p.email(), 1).get(0).subject()).contains("nouveau message");

        mvc.perform(as(put("/api/v1/portal/alert-preferences"), p.token()).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'messages':true,'documents':true,'appointments':true,'invoices':true,'language':'xx'}"))).andExpect(status().isBadRequest());
    }

    @Test
    void issuingAnInvoiceAndAskingForADocumentAlertTheClientWithoutAmountsOrTitles() throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String c = createClient(lawyer, name(), "Inv");
        String matter = createMatter(lawyer, c, "Secret merger matter");
        Portal p = portal(lawyer, c, true);

        String id = read(postJson(acc, "/api/v1/billing/invoices", "{'matterId':'%s','items':[{'description':'Fee','quantity':1,'unitAmount':987654}]}".formatted(matter)), "$.data.summary.id");
        postJson(acc, "/api/v1/billing/invoices/" + id + "/issue", "{}");
        postJson(lawyer, "/api/v1/clients/" + c + "/document-requests", "{'title':'Your passport copy'}");

        List<Message> got = waitFor(p.email(), 2);
        assertThat(got).hasSize(2);
        assertThat(got).allSatisfy(m -> assertThat(m.body()).doesNotContain("987654").doesNotContain("987,654").doesNotContain("merger").doesNotContain("passport"));
        assertThat(got).extracting(Message::subject).anyMatch(s -> s.contains("new invoice")).anyMatch(s -> s.contains("documents"));
    }

    @Test
    void aLoginThatIsNotActiveYetGetsNoEmail() throws Exception {
        String lawyer = token(user("LAWYER"));
        String c = createClient(lawyer, name(), "Pending");
        Portal p = portal(lawyer, c, false);
        message(lawyer, c, "hello");
        Thread.sleep(800);
        assertThat(alerts(p.email())).isEmpty();
    }
}
