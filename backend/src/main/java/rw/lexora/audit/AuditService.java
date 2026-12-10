package rw.lexora.audit;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import rw.lexora.identity.security.CurrentUser;
import tools.jackson.databind.json.JsonMapper;

/**
 * Append-only audit trail. Runs in the caller's transaction so a change and its audit record commit together.
 * Never put secrets, tokens or confidential legal content in {@code details}.
 */
@Service
public class AuditService {
    private final JdbcTemplate jdbc;
    private final JsonMapper json;

    public AuditService(JdbcTemplate jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /** Records a successful action performed by the authenticated user. */
    public void record(String action, String entityType, String entityId, Map<String, Object> details) {
        var actor = CurrentUser.get();
        write(actor.map(a -> a.id()).orElse(null), actor.map(a -> a.email()).orElse(null),
                action, entityType, entityId, "SUCCESS", details);
    }

    public void write(UUID actorId, String actorEmail, String action, String entityType, String entityId,
                      String outcome, Map<String, Object> details) {
        jdbc.update("""
                insert into audit_log (actor_user_id, actor_email, action, entity_type, entity_id, outcome,
                                       ip_address, correlation_id, details)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb)
                """,
                actorId, actorEmail, action, entityType, entityId, outcome, clientIp(),
                MDC.get("correlationId"), details == null ? null : json.writeValueAsString(details));
    }

    private static String clientIp() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes a
                ? ((HttpServletRequest) a.getRequest()).getRemoteAddr() : null;
    }
}