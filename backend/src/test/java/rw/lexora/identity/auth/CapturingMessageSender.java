package rw.lexora.identity.auth;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import rw.lexora.notification.MessageSender;

/** Test double that records outbound messages so tests can read reset/invite links. */
public class CapturingMessageSender implements MessageSender {
    public record Message(String to, String subject, String body) {}

    private final List<Message> messages = new CopyOnWriteArrayList<>();

    @Override
    public void send(String toEmail, String subject, String body) {
        messages.add(new Message(toEmail, subject, body));
    }

    public List<Message> to(String email) {
        return messages.stream().filter(m -> m.to().equalsIgnoreCase(email)).toList();
    }

    public String lastTokenFor(String email) {
        List<Message> ms = to(email);
        if (ms.isEmpty()) return null;
        Matcher m = Pattern.compile("token=([A-Za-z0-9_-]+)").matcher(ms.get(ms.size() - 1).body());
        return m.find() ? m.group(1) : null;
    }

    @TestConfiguration
    public static class Config {
        @Bean
        @Primary
        public CapturingMessageSender capturingMessageSender() {
            return new CapturingMessageSender();
        }
    }
}