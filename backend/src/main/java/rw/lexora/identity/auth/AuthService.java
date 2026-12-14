package rw.lexora.identity.auth;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.audit.AuditService;
import rw.lexora.common.api.ApiException;
import rw.lexora.identity.auth.AuthDtos.*;
import rw.lexora.identity.domain.RefreshToken;
import rw.lexora.identity.domain.User;
import rw.lexora.identity.domain.UserStatus;
import rw.lexora.identity.persistence.RefreshTokenRepository;
import rw.lexora.identity.persistence.UserRepository;
import rw.lexora.identity.security.*;

/**
 * Authentication use-cases. {@code noRollbackFor} is deliberate: failed-attempt counters, lockouts,
 * token-family revocation and audit records must persist even though the request ends with an error.
 */
@Service
@Transactional(noRollbackFor = ApiException.class)
public class AuthService {
    private final UserRepository users;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordTokenService passwordTokens;
    private final PasswordEncoder encoder;
    private final JwtService jwt;
    private final SecurityProperties props;
    private final AuditService audit;
    private final CryptoService crypto;
    private final TotpService totp;
    private final MfaPolicy mfaPolicy;
    private final MfaRecoveryService recovery;
    private final TotpReplayGuard replayGuard;
    private final String dummyHash;

    public AuthService(UserRepository users, RefreshTokenRepository refreshTokens, PasswordTokenService passwordTokens,
                       PasswordEncoder encoder, JwtService jwt, SecurityProperties props, AuditService audit,
                       CryptoService crypto, TotpService totp, MfaPolicy mfaPolicy,
                       MfaRecoveryService recovery, TotpReplayGuard replayGuard) {
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.passwordTokens = passwordTokens;
        this.encoder = encoder;
        this.jwt = jwt;
        this.props = props;
        this.audit = audit;
        this.crypto = crypto;
        this.totp = totp;
        this.mfaPolicy = mfaPolicy;
        this.replayGuard = replayGuard;
        this.recovery = recovery;
        this.dummyHash = encoder.encode("lexora-timing-equaliser");
    }

    public LoginResult login(LoginRequest req, ClientInfo ci) {
        String email = req.email().trim().toLowerCase();
        User user = users.findByEmailIgnoreCase(email).orElse(null);
        if (user == null) {
            encoder.matches(req.password(), dummyHash); // equalise timing for unknown accounts
            audit.write(null, email, "LOGIN_FAILED", "USER", null, "FAILURE", Map.of("reason", "unknown_account"));
            throw invalidCredentials();
        }
        Instant now = Instant.now();
        if (user.getLockedUntil() != null && user.getLockedUntil().isAfter(now)) {
            audit.write(user.getId(), email, "LOGIN_BLOCKED", "USER", user.getId().toString(), "FAILURE",
                    Map.of("reason", "locked"));
            throw new ApiException(HttpStatus.LOCKED, "ACCOUNT_LOCKED",
                    "Account temporarily locked. Try again later or reset your password.");
        }
        if (!encoder.matches(req.password(), user.getPasswordHash())) {
            registerFailure(user, "bad_password");
            throw invalidCredentials();
        }
        if (user.getStatus() != UserStatus.ACTIVE) {
            audit.write(user.getId(), email, "LOGIN_FAILED", "USER", user.getId().toString(), "FAILURE",
                    Map.of("reason", "status_" + user.getStatus()));
            throw invalidCredentials();
        }
        if (user.isMfaEnabled()) {
            if (req.mfaCode() == null || req.mfaCode().isBlank()) {
                throw new ApiException(HttpStatus.UNAUTHORIZED, "MFA_REQUIRED", "Enter your authentication code");
            }
            String code = req.mfaCode().trim();
            boolean ok = code.matches("\\d{6}")
                    ? verifyOnce(user, code)
                    : recovery.consume(user.getId(), code);
            if (ok && !code.matches("\\d{6}")) {
                audit.write(user.getId(), email, "MFA_RECOVERY_CODE_USED", "USER", user.getId().toString(), "SUCCESS", null);
            }
            if (!ok) {
                registerFailure(user, "bad_mfa_code");
                throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_MFA_CODE", "Invalid authentication code");
            }
        }
        user.setFailedLoginAttempts(0);
        user.setLockedUntil(null);
        user.setLastLoginAt(now);
        audit.write(user.getId(), user.getEmail(), "LOGIN_SUCCESS", "USER", user.getId().toString(), "SUCCESS", null);
        return issue(user, UUID.randomUUID(), ci);
    }

    /** Rotates the refresh token. Presenting an already-used token revokes the entire token family. */
    public LoginResult refresh(String rawToken, ClientInfo ci) {
        if (rawToken == null || rawToken.isBlank()) {
            throw invalidSession();
        }
        Instant now = Instant.now();
        RefreshToken token = refreshTokens.findByTokenHash(Hashing.sha256Hex(rawToken)).orElseThrow(AuthService::invalidSession);
        if (token.getRevokedAt() != null) {
            refreshTokens.revokeFamily(token.getFamilyId(), now);
            audit.write(token.getUserId(), null, "REFRESH_TOKEN_REUSE_DETECTED", "USER", token.getUserId().toString(),
                    "FAILURE", null);
            throw invalidSession();
        }
        User user = users.findById(token.getUserId()).filter(u -> u.getStatus() == UserStatus.ACTIVE).orElse(null);
        if (token.getExpiresAt().isBefore(now) || user == null) {
            refreshTokens.revokeFamily(token.getFamilyId(), now);
            throw invalidSession();
        }
        token.setRevokedAt(now);
        return issue(user, token.getFamilyId(), ci);
    }

    public void logout(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) return;
        refreshTokens.findByTokenHash(Hashing.sha256Hex(rawToken)).ifPresent(t -> {
            refreshTokens.revokeFamily(t.getFamilyId(), Instant.now());
            audit.write(t.getUserId(), null, "LOGOUT", "USER", t.getUserId().toString(), "SUCCESS", null);
        });
    }

    public void logoutAll(UUID userId) {
        refreshTokens.revokeAllForUser(userId, Instant.now());
        audit.record("LOGOUT_ALL_SESSIONS", "USER", userId.toString(), null);
    }

    public void changePassword(UUID userId, String current, String newPassword) {
        User user = users.findById(userId).orElseThrow(() -> ApiException.notFound("User"));
        if (!encoder.matches(current, user.getPasswordHash())) {
            audit.record("PASSWORD_CHANGE_FAILED", "USER", userId.toString(), null);
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_CURRENT_PASSWORD", "Current password is incorrect");
        }
        PasswordPolicy.validate(newPassword);
        user.setPasswordHash(encoder.encode(newPassword));
        refreshTokens.revokeAllForUser(userId, Instant.now());
        audit.record("PASSWORD_CHANGED", "USER", userId.toString(), null);
    }

    /** Always succeeds from the caller's view so account existence is never revealed. */
    public void forgotPassword(String email) {
        users.findByEmailIgnoreCase(email.trim()).filter(u -> u.getStatus() == UserStatus.ACTIVE).ifPresent(u -> {
            passwordTokens.sendReset(u);
            audit.write(u.getId(), u.getEmail(), "PASSWORD_RESET_REQUESTED", "USER", u.getId().toString(), "SUCCESS", null);
        });
    }

    public void resetPassword(String rawToken, String newPassword) {
        PasswordPolicy.validate(newPassword);
        var token = passwordTokens.consume(rawToken);
        User user = users.findById(token.getUserId()).orElseThrow(() -> ApiException.notFound("User"));
        user.setPasswordHash(encoder.encode(newPassword));
        user.setFailedLoginAttempts(0);
        user.setLockedUntil(null);
        if (user.getStatus() == UserStatus.PENDING) {
            user.setStatus(UserStatus.ACTIVE);
        }
        refreshTokens.revokeAllForUser(user.getId(), Instant.now());
        audit.write(user.getId(), user.getEmail(), "PASSWORD_RESET_COMPLETED", "USER", user.getId().toString(), "SUCCESS",
                Map.of("purpose", token.getPurpose().name()));
    }

    public MfaSetupResponse setupMfa(UUID userId) {
        User user = users.findById(userId).orElseThrow(() -> ApiException.notFound("User"));
        if (user.isMfaEnabled()) {
            throw ApiException.conflict("Multi-factor authentication is already enabled");
        }
        String secret = totp.newSecret();
        user.setMfaSecretEncrypted(crypto.encrypt(secret));
        return new MfaSetupResponse(secret, totp.otpauthUri("Lexora", user.getEmail(), secret));
    }

    /** A valid code, accepted only if its time step has not been used before. */
    private boolean verifyOnce(User user, String code) {
        var step = totp.matchingStep(crypto.decrypt(user.getMfaSecretEncrypted()), code, Instant.now());
        return step.isPresent() && replayGuard.claim(user.getId(), step.getAsLong());
    }

    public MfaEnabledResponse enableMfa(UUID userId, String code) {
        User user = users.findById(userId).orElseThrow(() -> ApiException.notFound("User"));
        if (user.getMfaSecretEncrypted() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MFA_NOT_SET_UP", "Start MFA set-up first");
        }
        if (!verifyOnce(user, code.trim())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_MFA_CODE", "Invalid authentication code");
        }
        user.setMfaEnabled(true);
        audit.record("MFA_ENABLED", "USER", userId.toString(), null);
        return new MfaEnabledResponse(recovery.generate(userId));
    }

    @Transactional(readOnly = true)
    public UserSummary me(UUID userId) {
        return summary(users.findById(userId).orElseThrow(() -> ApiException.notFound("User")));
    }

    private UserSummary summary(User u) {
        return UserSummary.from(u, mfaPolicy.isRequired(u), mfaPolicy.mustEnrol(u));
    }

    private LoginResult issue(User user, UUID family, ClientInfo ci) {
        String raw = Hashing.randomToken();
        RefreshToken t = new RefreshToken();
        t.setUserId(user.getId());
        t.setTokenHash(Hashing.sha256Hex(raw));
        t.setFamilyId(family);
        t.setExpiresAt(Instant.now().plus(Duration.ofDays(props.refreshTtlDays())));
        t.setCreatedIp(ci.ip());
        t.setUserAgent(ci.userAgent());
        refreshTokens.save(t);
        return new LoginResult(new AuthResponse(jwt.issue(user), jwt.ttlSeconds(), summary(user)), raw);
    }

    private void registerFailure(User user, String reason) {
        int attempts = user.getFailedLoginAttempts() + 1;
        if (attempts >= props.maxFailedAttempts()) {
            user.setLockedUntil(Instant.now().plus(Duration.ofMinutes(props.lockMinutes())));
            user.setFailedLoginAttempts(0);
            audit.write(user.getId(), user.getEmail(), "ACCOUNT_LOCKED", "USER", user.getId().toString(), "FAILURE",
                    Map.of("reason", reason));
        } else {
            user.setFailedLoginAttempts(attempts);
            audit.write(user.getId(), user.getEmail(), "LOGIN_FAILED", "USER", user.getId().toString(), "FAILURE",
                    Map.of("reason", reason));
        }
    }

    private static ApiException invalidCredentials() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Invalid email or password");
    }

    private static ApiException invalidSession() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_SESSION", "Session expired. Please sign in again.");
    }
}