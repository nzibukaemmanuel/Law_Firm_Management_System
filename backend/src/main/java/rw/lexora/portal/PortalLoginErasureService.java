package rw.lexora.portal;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.approvals.ApprovalService;
import rw.lexora.audit.AuditService;
import rw.lexora.common.api.ApiException;
import rw.lexora.identity.security.CurrentUser;

/**
 * Erases a client's portal login. The account row is kept (messages, uploads and the audit trail refer to it) but it is
 * anonymised and disabled, its sessions and links are removed, it is unlinked from the client and its email address
 * becomes free again. Needs a reason and, unless approvals are off, a second person's approval. The audit entry keeps
 * the user id, never the old name or email.
 */
@Service
public class PortalLoginErasureService {
    public record EraseRequest(@NotBlank @Size(max = 500) String reason) {}
    public record Outcome(boolean erased, ApprovalService.Request approval) {}

    private record Login(String fullName, String status) {}

    private final JdbcTemplate jdbc;
    private final ApprovalService approvals;
    private final AuditService audit;

    public PortalLoginErasureService(JdbcTemplate jdbc, ApprovalService approvals, AuditService audit) {
        this.jdbc = jdbc;
        this.approvals = approvals;
        this.audit = audit;
    }

    /** The login must belong to this client and must not be in use: revoke an active one first. */
    private Login require(UUID clientId, UUID userId) {
        List<Login> rows = jdbc.query("""
                select u.full_name, u.status from client_users cu join users u on u.id = cu.user_id
                where cu.user_id = ? and cu.client_id = ?
                """, (rs, i) -> new Login(rs.getString(1), rs.getString(2)), userId, clientId);
        if (rows.isEmpty()) throw ApiException.notFound("Portal user");
        Login l = rows.get(0);
        if (!"PENDING".equals(l.status()) && !"DISABLED".equals(l.status())) {
            throw new ApiException(HttpStatus.CONFLICT, "PORTAL_USER_IN_USE", "Revoke this person's access first. Only a login that is not in use can be erased.");
        }
        return l;
    }

    @Transactional
    public Outcome request(UUID clientId, UUID userId, String reason) {
        Login l = require(clientId, userId);
        String why = reason.trim();
        if (!approvals.required()) {
            erase(clientId, userId, why, CurrentUser.require().id(), null);
            return new Outcome(true, null);
        }
        String ref = jdbc.queryForObject("select reference from clients where id = ?", String.class, clientId);
        Map<String, Object> payload = new HashMap<>();
        payload.put("clientId", clientId.toString());
        payload.put("reason", why);
        return new Outcome(false, approvals.submit("PORTAL_ERASE", "PORTAL_USER", userId, l.fullName() + " (" + ref + ")",
                "Erase the portal login of " + l.fullName() + " for client " + ref + ": " + why, payload));
    }

    /** Called directly when approvals are off, and by the executor once someone else approves. */
    @Transactional
    void erase(UUID clientId, UUID userId, String reason, UUID requestedBy, UUID approvedBy) {
        require(clientId, userId);
        jdbc.update("delete from client_users where user_id = ? and client_id = ?", userId, clientId);
        jdbc.update("delete from refresh_tokens where user_id = ?", userId);
        jdbc.update("delete from password_tokens where user_id = ?", userId);
        jdbc.update("""
                update users set email = 'erased-' || id || '@erased.invalid', full_name = 'Erased user', phone = null,
                       password_hash = 'ERASED', status = 'DISABLED', mfa_enabled = false, mfa_secret_encrypted = null,
                       updated_at = now() where id = ?
                """, userId);
        Map<String, Object> details = new HashMap<>();
        details.put("userId", userId.toString());
        details.put("reason", reason);
        details.put("requestedBy", requestedBy.toString());
        if (approvedBy != null) details.put("approvedBy", approvedBy.toString());
        audit.record("PORTAL_LOGIN_ERASED", "CLIENT", clientId.toString(), details);
    }
}
