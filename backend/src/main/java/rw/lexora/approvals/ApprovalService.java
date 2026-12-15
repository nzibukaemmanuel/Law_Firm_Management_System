package rw.lexora.approvals;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.audit.AuditService;
import rw.lexora.common.api.ApiException;
import rw.lexora.identity.security.CurrentUser;
import rw.lexora.notification.NotificationService;
import tools.jackson.databind.json.JsonMapper;

/**
 * Four-eyes approval. A sensitive action is stored as a request; a different person holding APPROVAL_DECIDE
 * approves it, which runs the action as the original requester, or rejects it with a reason. Nobody decides their own.
 */
@Service
@Transactional
public class ApprovalService {
    public record Request(UUID id, String action, UUID entityId, String entityLabel, String summary, String status,
                          UUID requestedById, String requestedBy, Instant requestedAt, String decidedBy, Instant decidedAt,
                          String decisionNote, boolean canDecide, boolean canCancel) {}

    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final NotificationService notifications;
    private final JsonMapper json;
    private final ObjectProvider<ApprovalExecutor> executors;
    private final boolean enabled;

    public ApprovalService(JdbcTemplate jdbc, AuditService audit, NotificationService notifications, JsonMapper json,
                           ObjectProvider<ApprovalExecutor> executors, @Value("${lexora.approvals.enabled:true}") boolean enabled) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.notifications = notifications;
        this.json = json;
        this.executors = executors;
        this.enabled = enabled;
    }

    /** False only where the firm has switched approvals off (for example a one-person office). */
    public boolean required() {
        return enabled;
    }

    public Request submit(String action, UUID entityId, String label, String summary, Map<String, Object> payload) {
        return submit(action, "INVOICE", entityId, label, summary, payload);
    }

    /** @param entityType what the request is about (INVOICE, TRUST_ACCOUNT, ...); one open request per action and record */
    public Request submit(String action, String entityType, UUID entityId, String label, String summary, Map<String, Object> payload) {
        UUID me = CurrentUser.require().id();
        UUID id;
        try {
            id = jdbc.queryForObject("""
                    insert into approval_requests (action, entity_type, entity_id, entity_label, summary, payload, requested_by)
                    values (?, ?, ?, ?, ?, ?::jsonb, ?) returning id""", UUID.class, action, entityType, entityId, label, summary,
                    json.writeValueAsString(payload), me);
        } catch (DuplicateKeyException e) {
            throw new ApiException(HttpStatus.CONFLICT, "ALREADY_PENDING", "A request for this is already waiting for approval");
        }
        audit.record("APPROVAL_REQUESTED", "APPROVAL", id.toString(), Map.of("action", action, "entityId", entityId.toString()));
        jdbc.query("""
                select distinct u.id from users u join user_roles ur on ur.user_id = u.id
                join role_permissions rp on rp.role_id = ur.role_id join permissions p on p.id = rp.permission_id
                where p.code = 'APPROVAL_DECIDE' and u.status = 'ACTIVE' and u.id <> ?""",
                (rs, i) -> rs.getObject(1, UUID.class), me)
                .forEach(a -> notifications.notifyUser(a, "APPROVAL", "A request is waiting for your approval", "/approvals"));
        return get(id);
    }

    @Transactional(readOnly = true)
    public List<Request> list(String status) {
        String s = status == null || status.isBlank() ? null : status.toUpperCase();
        if (CurrentUser.has("APPROVAL_DECIDE")) return query("where (?::text is null or a.status = ?)", s, s);
        return query("where a.requested_by = ? and (?::text is null or a.status = ?)", CurrentUser.require().id(), s, s);
    }

    public Request decide(UUID id, boolean approve, String note) {
        UUID me = CurrentUser.require().id();
        var rows = jdbc.query("select action, entity_id, requested_by, status, payload::text from approval_requests where id = ? for update",
                (rs, i) -> new Object[] {rs.getString(1), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class), rs.getString(4), rs.getString(5)}, id);
        if (rows.isEmpty()) throw ApiException.notFound("Approval request");
        Object[] r = rows.get(0);
        UUID requester = (UUID) r[2];
        if (requester.equals(me)) throw new ApiException(HttpStatus.FORBIDDEN, "OWN_REQUEST", "You cannot decide your own request");
        if (!"PENDING".equals(r[3])) throw new ApiException(HttpStatus.CONFLICT, "ALREADY_DECIDED", "This request has already been decided");
        String n = note == null || note.isBlank() ? null : note.trim();
        if (!approve && n == null) throw ApiException.badRequest("NOTE_REQUIRED", "Give a reason when rejecting a request");
        if (approve) {
            String action = (String) r[0];
            @SuppressWarnings("unchecked")
            Map<String, Object> payload = json.readValue((String) r[4], Map.class);
            executors.stream().filter(e -> e.handles(action)).findFirst()
                    .orElseThrow(() -> new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "NO_EXECUTOR", "This request cannot be carried out"))
                    .execute(action, (UUID) r[1], requester, payload);
        }
        jdbc.update("update approval_requests set status = ?, decided_by = ?, decided_at = now(), decision_note = ? where id = ?",
                approve ? "APPROVED" : "REJECTED", me, n, id);
        audit.record(approve ? "APPROVAL_APPROVED" : "APPROVAL_REJECTED", "APPROVAL", id.toString(),
                Map.of("action", (String) r[0], "requestedBy", requester.toString()));
        notifications.notifyUser(requester, "APPROVAL", "Your request was " + (approve ? "approved" : "rejected"), "/approvals");
        return get(id);
    }

    public Request cancel(UUID id) {
        Request r = get(id);
        if (!r.requestedById().equals(CurrentUser.require().id())) throw ApiException.notFound("Approval request");
        if (!"PENDING".equals(r.status())) throw new ApiException(HttpStatus.CONFLICT, "ALREADY_DECIDED", "This request has already been decided");
        jdbc.update("update approval_requests set status = 'CANCELLED', decided_at = now() where id = ? and status = 'PENDING'", id);
        audit.record("APPROVAL_CANCELLED", "APPROVAL", id.toString(), null);
        return get(id);
    }

    private Request get(UUID id) {
        List<Request> l = query("where a.id = ?", id);
        if (l.isEmpty()) throw ApiException.notFound("Approval request");
        return l.get(0);
    }

    private List<Request> query(String where, Object... args) {
        UUID me = CurrentUser.require().id();
        boolean decider = CurrentUser.has("APPROVAL_DECIDE");
        return jdbc.query("""
                select a.id, a.action, a.entity_id, a.entity_label, a.summary, a.status, a.requested_by, r.full_name,
                       a.requested_at, d.full_name, a.decided_at, a.decision_note
                from approval_requests a join users r on r.id = a.requested_by left join users d on d.id = a.decided_by
                """ + where + " order by a.requested_at desc limit 300",
                (rs, i) -> {
                    UUID by = rs.getObject(7, UUID.class);
                    boolean pending = "PENDING".equals(rs.getString(6));
                    return new Request(rs.getObject(1, UUID.class), rs.getString(2), rs.getObject(3, UUID.class), rs.getString(4),
                            rs.getString(5), rs.getString(6), by, rs.getString(8), rs.getTimestamp(9).toInstant(), rs.getString(10),
                            rs.getTimestamp(11) == null ? null : rs.getTimestamp(11).toInstant(), rs.getString(12),
                            pending && decider && !by.equals(me), pending && by.equals(me));
                }, args);
    }
}
