package rw.lexora.notification;

/**
 * A way of actually handing an email to a mail server. Business code never uses this: it uses
 * {@link MessageSender} (the {@link EmailOutbox}), which queues the message first and retries on failure.
 */
public interface MailTransport {
    void send(String toEmail, String subject, String body);

    MessageSender.Status status();

    /** Sends and reports the outcome: null when it was handed over, otherwise the reason it was not. */
    default String sendChecked(String toEmail, String subject, String body) {
        send(toEmail, subject, body);
        return null;
    }

    /** True when a failure is worth retrying later, so the message goes through the outbox. */
    default boolean queued() { return false; }
}
