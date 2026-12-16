package rw.lexora.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import rw.lexora.support.ApiTestBase;

/** A mail-server outage must not lose a message: it is kept, retried, and only then reported as failed. */
class EmailOutboxIntegrationTest extends ApiTestBase {
    /** A mail server that can be switched between working and down. */
    static class FlakyTransport implements MailTransport {
        final AtomicReference<String> failure = new AtomicReference<>("connection refused");
        final List<String> delivered = new ArrayList<>();
        @Override public void send(String to, String subject, String body) { sendChecked(to, subject, body); }
        @Override public String sendChecked(String to, String subject, String body) {
            String f = failure.get();
            if (f == null) delivered.add(to + "|" + subject + "|" + body);
            return f;
        }
        @Override public MessageSender.Status status() { return new MessageSender.Status("SMTP", "test server"); }
        @Override public boolean queued() { return true; }
    }

    private FlakyTransport transport;
    private EmailOutbox outbox;

    @BeforeEach
    void setUp() {
        jdbc.update("delete from email_outbox");
        transport = new FlakyTransport();
        outbox = new EmailOutbox(transport, jdbc);
    }

    @Test
    void aMessageSentWhileTheServerIsDownIsKeptAndDeliveredLaterWithItsBodyErasedAfterwards() {
        outbox.send("client@firm.rw", "Reset your password", "link=secret");
        assertThat(transport.delivered).isEmpty();
        assertThat(jdbc.queryForObject("select status from email_outbox", String.class)).isEqualTo("PENDING");
        assertThat(outbox.summary().pending()).isEqualTo(1);

        outbox.retryDue(); // the wait is not over yet
        assertThat(transport.delivered).isEmpty();

        transport.failure.set(null);
        jdbc.update("update email_outbox set next_attempt_at = now() - interval '1 minute'");
        outbox.retryDue();

        assertThat(transport.delivered).containsExactly("client@firm.rw|Reset your password|link=secret");
        assertThat(jdbc.queryForObject("select status from email_outbox", String.class)).isEqualTo("SENT");
        assertThat(jdbc.queryForObject("select body from email_outbox", String.class)).isEmpty();
    }

    @Test
    void aMessageThatKeepsFailingIsMarkedFailedAfterTheLastAttemptAndItsBodyIsErased() {
        outbox.send("client@firm.rw", "Invitation", "link=secret");
        for (int i = 1; i < EmailOutbox.MAX_ATTEMPTS; i++) {
            jdbc.update("update email_outbox set next_attempt_at = now() - interval '1 minute'");
            outbox.retryDue();
        }
        assertThat(jdbc.queryForObject("select status from email_outbox", String.class)).isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("select attempts from email_outbox", Integer.class)).isEqualTo(EmailOutbox.MAX_ATTEMPTS);
        assertThat(jdbc.queryForObject("select body from email_outbox", String.class)).isEmpty();
        assertThat(jdbc.queryForObject("select last_error from email_outbox", String.class)).contains("connection refused");
        assertThat(outbox.summary().failed()).isEqualTo(1);
        assertThat(outbox.problems()).singleElement().satisfies(i -> assertThat(i.status()).isEqualTo("FAILED"));
    }

    @Test
    void aMessageThatGoesThroughAtOnceLeavesNoProblemBehind() {
        transport.failure.set(null);
        outbox.send("client@firm.rw", "Hello", "text");
        assertThat(transport.delivered).hasSize(1);
        assertThat(outbox.problems()).isEmpty();
    }

    @Test
    void withoutAMailServerTheMessageIsNotQueued() {
        EmailOutbox plain = new EmailOutbox(new NoopMessageSender(), jdbc);
        plain.send("client@firm.rw", "Hello", "text");
        assertThat(jdbc.queryForObject("select count(*) from email_outbox", Integer.class)).isZero();
    }

    @Test
    void onlyAnAdministratorSeesProblemsAndCanRemoveAFailedOne() throws Exception {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into email_outbox (id, to_email, subject, body, status, attempts, last_error, finished_at) values (?, 'x@firm.rw', 'Subject', '', 'FAILED', 9, 'down', now())", id);
        String admin = token(user("ADMINISTRATOR"));
        String lawyer = token(user("LAWYER"));
        mvc.perform(as(get("/api/v1/admin/email/outbox"), lawyer)).andExpect(status().isForbidden());
        mvc.perform(as(get("/api/v1/admin/email/outbox"), admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].subject").value("Subject")).andExpect(jsonPath("$.data[0].body").doesNotExist());
        mvc.perform(as(delete("/api/v1/admin/email/outbox/" + id), admin)).andExpect(status().isOk());
        mvc.perform(as(delete("/api/v1/admin/email/outbox/" + id), admin)).andExpect(status().isNotFound());
    }
}
