package rw.lexora.notification;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** Used until an email provider is configured (Phase 4). Never logs message bodies. */
@Component
@Profile("!dev")
public class NoopMessageSender implements MessageSender {
    private static final Logger log = LoggerFactory.getLogger(NoopMessageSender.class);

    @Override
    public void send(String toEmail, String subject, String body) {
        log.warn("No email provider configured; message '{}' was not delivered", subject);
    }
}