package rw.lexora.notification;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** Development only: prints messages (including reset links) to the log. */
@Component
@Profile("dev")
@ConditionalOnExpression("'${spring.mail.host:}' == ''")
public class DevLoggingMessageSender implements MailTransport {
    private static final Logger log = LoggerFactory.getLogger(DevLoggingMessageSender.class);

    @Override
    public MessageSender.Status status() {
        return new MessageSender.Status("DEV_LOG", "Development mode: emails are printed in the backend console and are not sent.");
    }

    @Override
    public void send(String toEmail, String subject, String body) {
        log.info("[DEV EMAIL] to={} subject={}\n{}", toEmail, subject, body);
    }
}