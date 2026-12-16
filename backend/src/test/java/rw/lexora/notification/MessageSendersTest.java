package rw.lexora.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

class MessageSendersTest {

    @Test
    void phoneNumbersAreNormalisedOrRejected() {
        assertThat(PhoneNumbers.toE164("0788 123 456")).contains("+250788123456");
        assertThat(PhoneNumbers.toE164("+250 788-123-456")).contains("+250788123456");
        assertThat(PhoneNumbers.toE164("250722000111")).contains("+250722000111");
        assertThat(PhoneNumbers.toE164("00250730000000")).contains("+250730000000");
        assertThat(PhoneNumbers.toE164("12345")).isEmpty();
        assertThat(PhoneNumbers.toE164("+254712345678")).isEmpty();
        assertThat(PhoneNumbers.toE164("0788123")).isEmpty();
        assertThat(PhoneNumbers.toE164(null)).isEmpty();
    }

    @Test
    void smtpSenderBuildsTheMessageAndSwallowsDeliveryFailure() {
        JavaMailSender mail = mock(JavaMailSender.class);
        SmtpMessageSender sender = new SmtpMessageSender(mail, "no-reply@firm.example", "smtp.firm.example", 587);
        sender.send("a@b.rw", "Subject", "Body");
        ArgumentCaptor<SimpleMailMessage> sent = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mail).send(sent.capture());
        assertThat(sent.getValue().getTo()).containsExactly("a@b.rw");
        assertThat(sent.getValue().getFrom()).isEqualTo("no-reply@firm.example");
        assertThat(sent.getValue().getText()).isEqualTo("Body");

        doThrow(new MailSendException("down")).when(mail).send(any(SimpleMailMessage.class));
        sender.send("a@b.rw", "Subject", "Body"); // must not throw
    }

    @Test
    void aCheckedSendReportsTheReasonAndStatusNamesTheServerWithoutASecret() {
        JavaMailSender mail = mock(JavaMailSender.class);
        SmtpMessageSender smtp = new SmtpMessageSender(mail, "no-reply@firm.example", "smtp.firm.example", 587);
        assertThat(smtp.sendChecked("a@b.rw", "Subject", "Body")).isNull();
        doThrow(new MailSendException("down")).when(mail).send(any(SimpleMailMessage.class));
        assertThat(smtp.sendChecked("a@b.rw", "Subject", "Body")).contains("MailSendException");
        assertThat(smtp.status().mode()).isEqualTo("SMTP");
        assertThat(smtp.status().detail()).contains("smtp.firm.example:587").contains("no-reply@firm.example");
        assertThat(new NoopMessageSender().sendChecked("a@b.rw", "S", "B")).contains("No email server");
        assertThat(new NoopMessageSender().status().mode()).isEqualTo("OFF");
    }

    @Test
    void smtpSenderNeedsAFromAddress() {
        assertThatThrownBy(() -> new SmtpMessageSender(mock(JavaMailSender.class), " ", "smtp.firm.example", 587))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aFailedEmailIsExplainedInPlainWords() {
        var rejected = new org.springframework.mail.MailAuthenticationException("Authentication failed",
                new jakarta.mail.AuthenticationFailedException("535-5.7.8 Username and Password not accepted."));
        String why = SmtpMessageSender.reason(rejected);
        assertThat(why).contains("MailAuthenticationException").contains("AuthenticationFailedException")
                .contains("Username and Password not accepted").contains("App Password");

        var unreachable = new MailSendException("Mail server connection failed",
                new java.net.ConnectException("Connection timed out"));
        assertThat(SmtpMessageSender.reason(unreachable)).contains("could not be reached").contains("Connection timed out");

        assertThat(SmtpMessageSender.reason(new MailSendException("odd"))).startsWith("MailSendException: odd");
        assertThat(SmtpMessageSender.reason(new MailSendException("x".repeat(500)))).hasSizeLessThan(400);
    }

    @Test
    void africasTalkingSenderPostsTheExpectedRequest() throws Exception {
        AtomicReference<String> body = new AtomicReference<>();
        AtomicReference<String> key = new AtomicReference<>();
        AtomicReference<String> path = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            body.set(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            key.set(ex.getRequestHeaders().getFirst("apiKey"));
            path.set(ex.getRequestURI().getPath());
            ex.sendResponseHeaders(201, -1);
            ex.close();
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort() + "/";
            AfricasTalkingSmsSender sms = new AfricasTalkingSmsSender(base, "sandbox", "secret-key", "LEXORA");
            assertThat(sms.send("0788123456", "Hello there")).isTrue();
            assertThat(path.get()).isEqualTo("/version1/messaging");
            assertThat(key.get()).isEqualTo("secret-key");
            assertThat(body.get()).contains("username=sandbox", "to=%2B250788123456", "message=Hello+there", "from=LEXORA");
            assertThat(body.get()).doesNotContain("secret-key");

            // An invalid number never reaches the provider.
            body.set(null);
            assertThat(sms.send("12345", "x")).isFalse();
            assertThat(body.get()).isNull();
        } finally {
            server.stop(0);
        }
    }

    @Test
    void africasTalkingSenderReportsProviderErrorsAndOutages() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> { ex.sendResponseHeaders(401, -1); ex.close(); });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            assertThat(new AfricasTalkingSmsSender(base, "u", "k", "").send("0788123456", "x")).isFalse();
        } finally {
            server.stop(0);
        }
        assertThat(new AfricasTalkingSmsSender("http://127.0.0.1:1", "u", "k", "").send("0788123456", "x")).isFalse();
        assertThatThrownBy(() -> new AfricasTalkingSmsSender("http://x", " ", "k", ""))
                .isInstanceOf(IllegalStateException.class);
    }
}
