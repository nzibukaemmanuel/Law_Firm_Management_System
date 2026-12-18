package rw.lexora.portal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import rw.lexora.identity.domain.User;
import rw.lexora.support.ApiTestBase;

/** A client message that waits two days for a reply is raised once with the lead lawyer. */
class UnansweredMessageIntegrationTest extends ApiTestBase {
    @Autowired UnansweredMessageService watch;

    private String name() { return "Un" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private void message(String client, String matter, String kind, User sender, String ago) {
        jdbc.update("""
                insert into messages (client_id, matter_id, sender_user_id, sender_kind, body, created_at)
                values (?::uuid, ?::uuid, ?, ?, 'Hello', now() - ?::interval)
                """, client, matter, sender.getId(), kind, ago);
    }

    private long told(User u) {
        return jdbc.queryForObject("select count(*) from notifications where user_id = ? and kind = 'CLIENT_MESSAGE_WAITING'", Long.class, u.getId());
    }

    private record Setup(User lead, String client, String matter) {}

    private Setup setup() throws Exception {
        User lead = user("LAWYER");
        String t = token(lead);
        String client = createClient(t, name(), "Wait");
        return new Setup(lead, client, createMatter(t, client, "Waiting matter"));
    }
    @Test
    void aMessageWaitingTwoDaysIsRaisedOnceWithTheLead() throws Exception {
        Setup s = setup();
        message(s.client(), s.matter(), "CLIENT", s.lead(), "3 days");
        watch.runOnce();
        assertThat(told(s.lead())).isEqualTo(1);
        watch.runOnce();
        assertThat(told(s.lead())).isEqualTo(1);
    }

    @Test
    void aFreshMessageIsNotRaisedYet() throws Exception {
        Setup s = setup();
        message(s.client(), s.matter(), "CLIENT", s.lead(), "20 hours");
        watch.runOnce();
        assertThat(told(s.lead())).isZero();
    }
    @Test
    void aMessageThatWasAnsweredIsNotRaised() throws Exception {
        Setup s = setup();
        message(s.client(), s.matter(), "CLIENT", s.lead(), "4 days");
        message(s.client(), s.matter(), "STAFF", s.lead(), "3 days");
        watch.runOnce();
        assertThat(told(s.lead())).isZero();
    }

    @Test
    void aReplyBeforeTheClientMessageDoesNotCount() throws Exception {
        Setup s = setup();
        message(s.client(), s.matter(), "STAFF", s.lead(), "5 days");
        message(s.client(), s.matter(), "CLIENT", s.lead(), "3 days");
        watch.runOnce();
        assertThat(told(s.lead())).isEqualTo(1);
    }

    @Test
    void aMessageOlderThanAMonthIsLeftAlone() throws Exception {
        Setup s = setup();
        message(s.client(), s.matter(), "CLIENT", s.lead(), "45 days");
        watch.runOnce();
        assertThat(told(s.lead())).isZero();
    }
    @Test
    void aGeneralMessageGoesToTheLeadOfTheClientsOpenMatter() throws Exception {
        Setup s = setup();
        jdbc.update("""
                insert into messages (client_id, sender_user_id, sender_kind, body, created_at)
                values (?::uuid, ?, 'CLIENT', 'General question', now() - interval '3 days')
                """, s.client(), s.lead().getId());
        watch.runOnce();
        assertThat(told(s.lead())).isEqualTo(1);
    }

    @Test
    void theNotificationCarriesNoMessageText() throws Exception {
        Setup s = setup();
        jdbc.update("insert into messages (client_id, matter_id, sender_user_id, sender_kind, body, created_at) values (?::uuid, ?::uuid, ?, 'CLIENT', 'Secret settlement figure', now() - interval '3 days')",
                s.client(), s.matter(), s.lead().getId());
        watch.runOnce();
        String text = jdbc.queryForObject("select string_agg(title || coalesce(link, ''), ' ') from notifications where user_id = ? and kind = 'CLIENT_MESSAGE_WAITING'", String.class, s.lead().getId());
        assertThat(text).doesNotContain("Secret");
    }
}
