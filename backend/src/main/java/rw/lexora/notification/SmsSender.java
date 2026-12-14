package rw.lexora.notification;

/** Delivery abstraction for text messages. Keep the text generic: no client names or case details. */
public interface SmsSender {
    /** @return true when the provider accepted the message */
    boolean send(String phone, String text);
}
