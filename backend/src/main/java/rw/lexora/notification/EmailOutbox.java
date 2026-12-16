package rw.lexora.notification;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Every email goes through here. When a real mail server is set up the message is stored first, sent at once,
 * and if the server refuses or is down it is retried with growing waits for about a day before it is marked
 * failed. Without a mail server (development, or none set up) it is passed straight to the transport.
 * The body is erased from the table once the message is finished, and the log never holds recipient or body.
 */
@Service
public class EmailOutbox implements MessageSender {
    private static final Logger log = LoggerFactory.getLogger(EmailOutbox.class);
    /** Minutes to wait after the 1st, 2nd, ... failed attempt. A 9th failure marks the message failed (about a day in). */
    static final int[] WAIT_MINUTES = {1, 5, 15, 60, 180, 360, 720, 720};
    static final int MAX_ATTEMPTS = WAIT_MINUTES.length + 1;

    public record Item(UUID id, String toEmail, String subject, String status, int attempts, String lastError,
                       java.time.Instant createdAt, java.time.Instant nextAttemptAt) {}

    public record Summary(long pending, long failed, long oldestPendingMinutes) {}

    private final MailTransport transport;
    private final JdbcTemplate jdbc;

    public EmailOutbox(MailTransport transport, JdbcTemplate jdbc) {
        this.transport = transport;
        this.jdbc = jdbc;
    }

    @Override
    public void send(String toEmail, String subject, String body) {
        if (!transport.queued()) {
            transport.send(toEmail, subject, body);
            return;
        }
        UUID id = UUID.randomUUID();
        jdbc.update("insert into email_outbox (id, to_email, subject, body) values (?, ?, ?, ?)",
                id, toEmail, truncate(subject, 300), body);
        attempt(id, toEmail, subject, body, 0);
    }

    /** The administrator's test goes straight to the server so its reply can be shown. Nothing is queued. */
    @Override
    public String sendChecked(String toEmail, String subject, String body) {
        return transport.sendChecked(toEmail, subject, body);
    }

    @Override
    public Status status() {
        Status s = transport.status();
        return transport.queued() ? new Status(s.mode(), s.detail() + " Failed messages are retried for about a day.") : s;
    }

    private void attempt(UUID id, String to, String subject, String body, int priorAttempts) {
        String failure = transport.sendChecked(to, subject, body);
        if (failure == null) {
            jdbc.update("update email_outbox set status = 'SENT', attempts = ?, body = '', last_error = null, finished_at = now() where id = ?",
                    priorAttempts + 1, id);
            return;
        }
        int attempts = priorAttempts + 1;
        log.warn("Email '{}' was not delivered (attempt {}): {}", subject, attempts, failure);
        if (attempts >= MAX_ATTEMPTS) {
            jdbc.update("update email_outbox set status = 'FAILED', attempts = ?, body = '', last_error = ?, finished_at = now() where id = ?",
                    attempts, truncate(failure, 500), id);
        } else {
            jdbc.update("update email_outbox set attempts = ?, last_error = ?, next_attempt_at = now() + make_interval(mins => ?) where id = ?",
                    attempts, truncate(failure, 500), WAIT_MINUTES[attempts - 1], id);
        }
    }

    /** Picks up messages whose wait is over. Each is claimed first so two servers never send the same one. */
    @Scheduled(initialDelayString = "PT30S", fixedDelayString = "PT1M")
    public void retryDue() {
        if (!transport.queued()) return;
        List<Map<String, Object>> due = jdbc.queryForList(
                "select id, to_email, subject, body, attempts from email_outbox where status = 'PENDING' and next_attempt_at <= now() "
                        + "order by next_attempt_at limit 50");
        for (Map<String, Object> row : due) {
            UUID id = (UUID) row.get("id");
            int claimed = jdbc.update("update email_outbox set next_attempt_at = now() + interval '10 minutes' where id = ? and status = 'PENDING' and next_attempt_at <= now()", id);
            if (claimed == 1) attempt(id, (String) row.get("to_email"), (String) row.get("subject"), (String) row.get("body"), (Integer) row.get("attempts"));
        }
    }

    /** Sent messages are not needed after a week; failed ones stay visible for 30 days. */
    @Scheduled(initialDelayString = "PT10M", fixedDelayString = "PT6H")
    public void purge() {
        jdbc.update("delete from email_outbox where status = 'SENT' and finished_at < now() - interval '7 days'");
        jdbc.update("delete from email_outbox where status = 'FAILED' and finished_at < now() - interval '30 days'");
    }

    public Summary summary() {
        return jdbc.queryForObject("""
                select count(*) filter (where status = 'PENDING' and attempts > 0),
                       count(*) filter (where status = 'FAILED'),
                       coalesce(extract(epoch from now() - min(created_at) filter (where status = 'PENDING' and attempts > 0)) / 60, 0)::bigint
                from email_outbox""",
                (rs, n) -> new Summary(rs.getLong(1), rs.getLong(2), rs.getLong(3)));
    }

    /** Messages that did not go through first time: recipient and subject only, never the body. */
    public List<Item> problems() {
        return jdbc.query("""
                select id, to_email, subject, status, attempts, last_error, created_at, next_attempt_at from email_outbox
                where status = 'FAILED' or (status = 'PENDING' and attempts > 0) order by created_at desc limit 200""",
                (rs, n) -> new Item(rs.getObject("id", UUID.class), rs.getString("to_email"), rs.getString("subject"),
                        rs.getString("status"), rs.getInt("attempts"), rs.getString("last_error"),
                        rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("next_attempt_at").toInstant()));
    }

    /** Failed messages had their body erased, so they cannot be re-sent; this removes one from the list. */
    public boolean dismiss(UUID id) {
        return jdbc.update("delete from email_outbox where id = ? and status = 'FAILED'", id) == 1;
    }

    private static String truncate(String s, int max) { return s == null ? "" : s.length() > max ? s.substring(0, max) : s; }

}
