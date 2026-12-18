package rw.lexora.identity.auth;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.audit.AuditService;
import rw.lexora.common.api.ApiException;
import rw.lexora.identity.security.Hashing;

/**
 * The places a person is signed in. One sign-in is one refresh-token family (the token rotates, the family stays).
 * A person can end one of their own sign-ins, or all but the one they are using. The short access token already
 * issued stays valid until it expires; only the ability to renew it is taken away.
 */
@Service
@Transactional
public class SessionService {
    public record SignIn(UUID id, String device, String ip, Instant signedInAt, Instant lastUsedAt, boolean current) {}

    private final JdbcTemplate jdbc;
    private final AuditService audit;

    public SessionService(JdbcTemplate jdbc, AuditService audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<SignIn> list(UUID userId, String currentRefreshToken) {
        String hash = hashOrEmpty(currentRefreshToken);
        return jdbc.query("""
                select family_id, min(created_at), max(created_at),
                       (array_agg(created_ip order by created_at desc))[1], (array_agg(user_agent order by created_at desc))[1],
                       bool_or(token_hash = ?)
                from refresh_tokens where user_id = ?
                group by family_id
                having bool_or(revoked_at is null and expires_at > now())
                order by max(created_at) desc
                """, (rs, i) -> new SignIn(rs.getObject(1, UUID.class), DeviceLabel.of(rs.getString(5)), rs.getString(4),
                rs.getTimestamp(2).toInstant(), rs.getTimestamp(3).toInstant(), rs.getBoolean(6)), hash, userId);
    }

    public void end(UUID userId, UUID familyId, String currentRefreshToken) {
        if (isCurrent(userId, familyId, currentRefreshToken)) {
            throw ApiException.badRequest("CURRENT_SESSION", "This is the sign-in you are using. Use Sign out instead.");
        }
        int n = jdbc.update("update refresh_tokens set revoked_at = now() where family_id = ? and user_id = ? and revoked_at is null", familyId, userId);
        if (n == 0) throw ApiException.notFound("Sign-in");
        audit.record("SESSION_ENDED", "USER", userId.toString(), java.util.Map.of("session", familyId.toString()));
    }

    /** Ends every sign-in except the one making the request. Needs to know which one that is. */
    public int endOthers(UUID userId, String currentRefreshToken) {
        UUID mine = currentFamily(userId, currentRefreshToken);
        if (mine == null) throw ApiException.badRequest("CURRENT_SESSION_UNKNOWN", "Cannot tell which sign-in is yours. Use Sign out everywhere.");
        int n = jdbc.update("update refresh_tokens set revoked_at = now() where user_id = ? and family_id <> ? and revoked_at is null", userId, mine);
        audit.record("SESSIONS_ENDED_OTHERS", "USER", userId.toString(), java.util.Map.of("count", n));
        return n;
    }

    private boolean isCurrent(UUID userId, UUID familyId, String token) {
        return familyId.equals(currentFamily(userId, token));
    }

    private UUID currentFamily(UUID userId, String token) {
        if (token == null || token.isBlank()) return null;
        List<UUID> f = jdbc.query("select family_id from refresh_tokens where token_hash = ? and user_id = ?",
                (rs, i) -> rs.getObject(1, UUID.class), Hashing.sha256Hex(token), userId);
        return f.isEmpty() ? null : f.get(0);
    }

    private static String hashOrEmpty(String token) {
        return token == null || token.isBlank() ? "" : Hashing.sha256Hex(token);
    }
}
