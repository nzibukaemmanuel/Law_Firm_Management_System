package rw.lexora.notification;

/**
 * Delivery abstraction for outbound messages. Providers (SMTP, API email) implement this so business
 * logic never depends on a specific vendor. Do not include confidential legal details in messages.
 */
public interface MessageSender {
    void send(String toEmail, String subject, String body);

    /** How email is set up, for the administrator check. Never includes a password. */
    record Status(String mode, String detail) {}

    default Status status() { return new Status("UNKNOWN", ""); }

    /** Sends and reports the outcome: null when it was handed over, otherwise the reason it was not. */
    default String sendChecked(String toEmail, String subject, String body) {
        send(toEmail, subject, body);
        return null;
    }
}