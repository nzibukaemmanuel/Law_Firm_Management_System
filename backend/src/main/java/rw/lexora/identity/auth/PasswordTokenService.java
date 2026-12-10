package rw.lexora.identity.auth;

import java.time.Duration;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import rw.lexora.common.api.ApiException;
import rw.lexora.identity.domain.PasswordToken;
import rw.lexora.identity.domain.User;
import rw.lexora.identity.persistence.PasswordTokenRepository;
import rw.lexora.identity.security.Hashing;
import rw.lexora.notification.MessageSender;

/** Creates, delivers and consumes one-time password reset / invite tokens. */
@Service
public class PasswordTokenService {
    private final PasswordTokenRepository tokens;
    private final MessageSender sender;
    private final String frontendUrl;

    public PasswordTokenService(PasswordTokenRepository tokens, MessageSender sender,
                                @Value("${lexora.frontend-url}") String frontendUrl) {
        this.tokens = tokens;
        this.sender = sender;
        this.frontendUrl = frontendUrl;
    }

    public void sendReset(User user) {
        String raw = create(user, PasswordToken.Purpose.RESET, Duration.ofMinutes(60));
        sender.send(user.getEmail(), "Reset your Lexora password",
                "Hello " + user.getFullName() + ",\n\nUse this link to choose a new password (valid for 60 minutes):\n"
                        + frontendUrl + "/reset-password?token=" + raw
                        + "\n\nIf you did not request this, you can ignore this message.");
    }

    public void sendInvite(User user) {
        String raw = create(user, PasswordToken.Purpose.INVITE, Duration.ofHours(72));
        sender.send(user.getEmail(), "Your Lexora account",
                "Hello " + user.getFullName() + ",\n\nAn account has been created for you. Set your password here (valid for 72 hours):\n"
                        + frontendUrl + "/reset-password?token=" + raw);
    }

    /** Validates the raw token, marks it used and returns it. */
    public PasswordToken consume(String raw) {
        PasswordToken t = tokens.findByTokenHash(Hashing.sha256Hex(raw))
                .orElseThrow(PasswordTokenService::invalid);
        if (t.getUsedAt() != null || t.getExpiresAt().isBefore(Instant.now())) {
            throw invalid();
        }
        t.setUsedAt(Instant.now());
        return t;
    }

    private String create(User user, PasswordToken.Purpose purpose, Duration ttl) {
        tokens.invalidateOpenTokens(user.getId(), Instant.now());
        String raw = Hashing.randomToken();
        PasswordToken t = new PasswordToken();
        t.setUserId(user.getId());
        t.setTokenHash(Hashing.sha256Hex(raw));
        t.setPurpose(purpose);
        t.setExpiresAt(Instant.now().plus(ttl));
        tokens.save(t);
        return raw;
    }

    private static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_TOKEN", "This link is invalid or has expired");
    }
}