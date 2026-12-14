package rw.lexora.notification;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;

/**
 * Sends SMS through Africa's Talking. Used only when SMS_API_KEY is set. The key is sent in a header and is never
 * logged; neither is the number or the text. For testing use username "sandbox" and the sandbox base URL.
 */
@Component
@ConditionalOnExpression("'${lexora.sms.api-key:}' != ''")
public class AfricasTalkingSmsSender implements SmsSender {
    private static final Logger log = LoggerFactory.getLogger(AfricasTalkingSmsSender.class);

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final String endpoint;
    private final String username;
    private final String apiKey;
    private final String senderId;

    public AfricasTalkingSmsSender(
            @Value("${lexora.sms.base-url:https://api.africastalking.com}") String baseUrl,
            @Value("${lexora.sms.username:}") String username,
            @Value("${lexora.sms.api-key}") String apiKey,
            @Value("${lexora.sms.sender-id:}") String senderId) {
        if (username == null || username.isBlank()) {
            throw new IllegalStateException("SMS_USERNAME must be set when SMS_API_KEY is set");
        }
        this.endpoint = baseUrl.replaceAll("/+$", "") + "/version1/messaging";
        this.username = username;
        this.apiKey = apiKey;
        this.senderId = senderId;
    }

    @Override
    public boolean send(String phone, String text) {
        var number = PhoneNumbers.toE164(phone);
        if (number.isEmpty()) {
            log.warn("SMS not sent: the number is not a valid Rwandan mobile number");
            return false;
        }
        Map<String, String> form = new LinkedHashMap<>();
        form.put("username", username);
        form.put("to", number.get());
        form.put("message", text);
        if (senderId != null && !senderId.isBlank()) form.put("from", senderId);
        String body = form.entrySet().stream()
                .map(e -> e.getKey() + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
        HttpRequest req = HttpRequest.newBuilder(URI.create(endpoint)).timeout(Duration.ofSeconds(10))
                .header("apiKey", apiKey).header("Accept", "application/json")
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        try {
            HttpResponse<Void> res = http.send(req, HttpResponse.BodyHandlers.discarding());
            if (res.statusCode() == 201 || res.statusCode() == 200) return true;
            log.warn("SMS provider rejected the message with HTTP {}", res.statusCode());
        } catch (IOException e) {
            log.warn("SMS was not delivered: {}", e.getClass().getSimpleName());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return false;
    }
}
