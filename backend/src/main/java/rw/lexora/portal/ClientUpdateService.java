package rw.lexora.portal;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.audit.AuditService;
import rw.lexora.common.api.ApiException;
import rw.lexora.identity.security.CurrentUser;
import rw.lexora.matters.MatterAccessService;

/**
 * Progress updates for the client. A lawyer writes them for the client to read; the internal timeline, notes and the
 * reasons behind status changes are never shown to the client. The audit log records that an update was published
 * or retracted, never its words.
 */
@Service
@Transactional
public class ClientUpdateService {
    public record Update(UUID id, String title, String body, Instant createdAt, String author, boolean retracted) {}

    /** The next step the client is told about, with an optional date. */
    public record NextStep(String text, LocalDate on) {}

    /** One line of the client's progress view: an update the firm wrote, or a plain status event. */
    public record ProgressItem(String kind, String title, String body, Instant at, UUID ref) {
        public ProgressItem(String kind, String title, String body, Instant at) { this(kind, title, body, at, null); }
    }

    private static final Map<String, String> STATUS = Map.of("NEW", "New", "UNDER_REVIEW", "Under review", "ACTIVE", "Active",
            "PENDING", "Waiting", "ON_HOLD", "On hold", "CLOSED", "Closed", "ARCHIVED", "Archived");

    private final JdbcTemplate jdbc;
    private final MatterAccessService access;
    private final AuditService audit;
    private final ClientAlertService alerts;
    private final rw.lexora.notification.NotificationService notifications;

    public ClientUpdateService(JdbcTemplate jdbc, MatterAccessService access, AuditService audit,
                               ClientAlertService alerts, rw.lexora.notification.NotificationService notifications) {
        this.alerts = alerts;
        this.notifications = notifications;
        this.jdbc = jdbc;
        this.access = access;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<Update> list(UUID matterId) {
        access.requireReadable(matterId);
        return jdbc.query("""
                select u.id, u.title, u.body, u.created_at, a.full_name, u.retracted_at is not null
                from matter_client_updates u left join users a on a.id = u.created_by
                where u.matter_id = ? order by u.created_at desc
                """, (rs, i) -> new Update(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
                rs.getTimestamp(4).toInstant(), rs.getString(5), rs.getBoolean(6)), matterId);
    }

    @Transactional(readOnly = true)
    public NextStep nextStep(UUID matterId) {
        access.requireReadable(matterId);
        return jdbc.queryForObject("select client_next_step, client_next_step_on from matters where id = ?",
                (rs, i) -> new NextStep(rs.getString(1), rs.getDate(2) == null ? null : rs.getDate(2).toLocalDate()), matterId);
    }

    /** Sets (or, with blank text, clears) the next step. The client is told only when it changes to something new. */
    public NextStep setNextStep(UUID matterId, String text, LocalDate on) {
        access.requireWritable(matterId);
        String t = text == null || text.isBlank() ? null : text.trim();
        if (t == null && on != null) throw ApiException.badRequest("NEXT_STEP_REQUIRED", "Write the next step, or clear the date");
        NextStep before = nextStep(matterId);
        jdbc.update("update matters set client_next_step = ?, client_next_step_on = ? where id = ?", t, on == null ? null : java.sql.Date.valueOf(on), matterId);
        audit.record("CLIENT_NEXT_STEP_SET", "MATTER", matterId.toString(), Map.of("cleared", t == null));
        if (t != null && !t.equals(before.text())) {
            alerts.notifyClient(notifications, jdbc.queryForObject("select client_id from matters where id = ?", UUID.class, matterId),
                    "MATTER_UPDATE", "The next step on your matter has changed", "/portal");
        }
        return new NextStep(t, on);
    }

    public Update publish(UUID matterId, String title, String body) {
        access.requireWritable(matterId);
        UUID id = jdbc.queryForObject("""
                insert into matter_client_updates (matter_id, title, body, created_by) values (?, ?, ?, ?) returning id
                """, UUID.class, matterId, title.trim(), body == null || body.isBlank() ? null : body.trim(),
                CurrentUser.require().id());
        audit.record("CLIENT_UPDATE_PUBLISHED", "MATTER", matterId.toString(), Map.of("updateId", id.toString()));
        alerts.notifyClient(notifications, jdbc.queryForObject("select client_id from matters where id = ?", UUID.class, matterId),
                "MATTER_UPDATE", "Update on your matter: " + title.trim(), "/portal");
        return list(matterId).stream().filter(u -> u.id().equals(id)).findFirst().orElseThrow();
    }

    /** Takes an update away from the client's view. The row stays, so the history of what the client was told is kept. */
    public void retract(UUID matterId, UUID updateId) {
        access.requireWritable(matterId);
        int n = jdbc.update("""
                update matter_client_updates set retracted_at = now(), retracted_by = ?
                where id = ? and matter_id = ? and retracted_at is null
                """, CurrentUser.require().id(), updateId, matterId);
        if (n == 0) throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Update not found");
        audit.record("CLIENT_UPDATE_RETRACTED", "MATTER", matterId.toString(), Map.of("updateId", updateId.toString()));
    }

    /** What the client sees for one of their own matters, newest first. The caller has already checked ownership. */
    @Transactional(readOnly = true)
    public List<ProgressItem> progressFor(UUID matterId) {
        List<ProgressItem> out = new ArrayList<>();
        jdbc.query("""
                select title, body, created_at from matter_client_updates where matter_id = ? and retracted_at is null
                """, rs -> {
            out.add(new ProgressItem("UPDATE", rs.getString(1), rs.getString(2), rs.getTimestamp(3).toInstant()));
        }, matterId);
        jdbc.query("select from_status, to_status, changed_at from matter_status_history where matter_id = ?", rs -> {
            String to = STATUS.getOrDefault(rs.getString(2), rs.getString(2));
            out.add(new ProgressItem(rs.getString(1) == null ? "OPENED" : "STATUS",
                    rs.getString(1) == null ? "Your matter was opened" : "Your matter is now: " + to, null,
                    rs.getTimestamp(3).toInstant()));
        }, matterId);
        out.sort(Comparator.comparing(ProgressItem::at).reversed());
        return out;
    }
}
