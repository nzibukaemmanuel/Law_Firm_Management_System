package rw.lexora.notification;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** Used when no SMTP server is configured. Never logs message bodies. */
@Component
@Profile("!dev")
@ConditionalOnExpression("'${spring.mail.host:}' == ''")
public class NoopMessageSender implements MailTransport {
    private static final Logger log = LoggerFactory.getLogger(NoopMessageSender.class);

    @Override
    public MessageSender.Status status() {
        return new MessageSender.Status("OFF", "No email server is configured, so no email is sent. Set spring.mail.host and lexora.mail.from.");
    }

    @Override
    public String sendChecked(String toEmail, String subject, String body) {
        return "No email server is configured. Set spring.mail.host and lexora.mail.from.";
    }

    @Override
    public void send(String toEmail, String subject, String body) {
        log.warn("No email provider configured; message '{}' was not delivered", subject);
    }
}