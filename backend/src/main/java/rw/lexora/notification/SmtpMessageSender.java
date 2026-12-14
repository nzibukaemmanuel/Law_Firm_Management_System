package rw.lexora.notification;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

/**
 * Sends email through the SMTP server named by SPRING_MAIL_HOST. A delivery failure is logged without the
 * recipient or body and is not thrown, so a mail outage cannot reveal whether an account exists on the
 * password-reset screen or stop the reminder job.
 */
@Component
@ConditionalOnExpression("'${spring.mail.host:}' != ''")
public class SmtpMessageSender implements MessageSender {
    private static final Logger log = LoggerFactory.getLogger(SmtpMessageSender.class);

    private final JavaMailSender mail;
    private final String from;

    public SmtpMessageSender(JavaMailSender mail, @Value("${lexora.mail.from:}") String from) {
        if (from == null || from.isBlank()) {
            throw new IllegalStateException("LEXORA_MAIL_FROM must be set when SPRING_MAIL_HOST is set");
        }
        this.mail = mail;
        this.from = from;
    }

    @Override
    public void send(String toEmail, String subject, String body) {
        SimpleMailMessage m = new SimpleMailMessage();
        m.setFrom(from);
        m.setTo(toEmail);
        m.setSubject(subject);
        m.setText(body);
        try {
            mail.send(m);
        } catch (MailException e) {
            log.warn("Email '{}' was not delivered: {}", subject, e.getClass().getSimpleName());
        }
    }
}
