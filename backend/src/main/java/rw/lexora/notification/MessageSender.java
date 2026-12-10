package rw.lexora.notification;

/**
 * Delivery abstraction for outbound messages. Providers (SMTP, API email) implement this so business
 * logic never depends on a specific vendor. Do not include confidential legal details in messages.
 */
public interface MessageSender {
    void send(String toEmail, String subject, String body);
}