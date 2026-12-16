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
public class SmtpMessageSender implements MailTransport {
    private static final Logger log = LoggerFactory.getLogger(SmtpMessageSender.class);

    private final JavaMailSender mail;
    private final String from;
    private final String server;

    public SmtpMessageSender(JavaMailSender mail, @Value("${lexora.mail.from:}") String from,
                             @Value("${spring.mail.host:}") String host, @Value("${spring.mail.port:25}") int port) {
        if (from == null || from.isBlank()) {
            throw new IllegalStateException("LEXORA_MAIL_FROM must be set when SPRING_MAIL_HOST is set");
        }
        this.mail = mail;
        this.from = from;
        this.server = host + ":" + port;
        log.info("Email sending is on: server {}:{}, sent from {}", host, port, from);
    }

    @Override
    public boolean queued() { return true; }

    @Override
    public void send(String toEmail, String subject, String body) {
        String failure = sendChecked(toEmail, subject, body);
        if (failure != null) log.warn("Email '{}' was not delivered: {}", subject, failure);
    }

    @Override
    public String sendChecked(String toEmail, String subject, String body) {
        SimpleMailMessage m = new SimpleMailMessage();
        m.setFrom(from);
        m.setTo(toEmail);
        m.setSubject(subject);
        m.setText(body);
        try {
            mail.send(m);
            return null;
        } catch (MailException e) {
            return reason(e);
        }
    }

    @Override
    public MessageSender.Status status() {
        return new MessageSender.Status("SMTP", "Sending through " + server + " as " + from);
    }

    /**
     * What went wrong, for the log: the exception and the mail server's own reply (which never contains the
     * password), plus a plain-words hint for the usual causes.
     */
    static String reason(Throwable error) {
        Throwable root = error;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        String detail = root.getMessage() == null ? "" : root.getMessage().replaceAll("\\s+", " ").trim();
        if (detail.length() > 300) detail = detail.substring(0, 300) + "...";
        String all = (error.getClass().getName() + " " + root.getClass().getName() + " " + detail).toLowerCase();
        String hint = "";
        if (all.contains("authentication") || all.contains(" 535") || all.contains("535-") || all.contains("username and password not accepted")) {
            hint = " (the server rejected the login: check spring.mail.username and spring.mail.password; Gmail needs an App Password, not the account password)";
        } else if (all.contains("connect") || all.contains("unknownhost") || all.contains("timed out")) {
            hint = " (the mail server could not be reached: check spring.mail.host and port, and that outgoing connections are allowed)";
        } else if (all.contains("starttls") || all.contains("ssl") || all.contains("tls")) {
            hint = " (secure connection failed: for port 587 set mail.smtp.starttls.enable to true)";
        }
        return error.getClass().getSimpleName() + (root == error ? "" : " / " + root.getClass().getSimpleName())
                + (detail.isEmpty() ? "" : ": " + detail) + hint;
    }
}
