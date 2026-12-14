package rw.lexora.identity.security;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/** Security settings. Secrets come from the environment only; the app refuses to start without them. */
@Validated
@ConfigurationProperties("lexora.security")
public record SecurityProperties(
        @NotBlank(message = "JWT_SECRET must be set (>= 32 bytes)") String jwtSecret,
        @NotBlank(message = "ENCRYPTION_KEY must be set (base64, 32 bytes)") String encryptionKey,
        @DefaultValue("10") int accessTtlMinutes,
        @DefaultValue("7") int refreshTtlDays,
        @DefaultValue("false") boolean cookieSecure,
        @DefaultValue("20") int rateLimitPerMinute,
        @DefaultValue("5") int maxFailedAttempts,
        @DefaultValue("15") int lockMinutes,
        @DefaultValue("true") boolean mfaEnforced) {
}