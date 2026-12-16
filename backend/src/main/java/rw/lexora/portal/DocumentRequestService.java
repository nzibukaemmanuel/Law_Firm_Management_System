package rw.lexora.portal;

import java.time.LocalDate;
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

/**
 * "Please send us your title deed": a lawyer asks a client for a document, the client sees it as an item to do and
 * uploads against it. The upload still goes through the normal review: the request is only fulfilled when staff accept
 * the file, and goes back to open if they reject it.
 */
@Service
@Transactional
public class DocumentRequestService {
    public record Item(UUID id, UUID matterId, String matterReference, String title, String description, LocalDate dueDate,
                       String status, boolean overdue, String requestedBy, java.time.Instant createdAt) {}

    private static final String SELECT = """
            select r.id, r.matter_id, m.reference, r.title, r.description, r.due_date, r.status,
                   r.due_date is not null and r.due_date < current_date and r.status = 'OPEN', u.full_name, r.created_at
            from document_requests r left join matters m on m.id = r.matter_id left join users u on u.id = r.requested_by
            """;

    private final JdbcTemplate jdbc;
    private final AuditService audit;

    private final ClientAlertService alerts;
    private final rw.lexora.notification.NotificationService notifications;

    public DocumentRequestService(JdbcTemplate jdbc, AuditService audit, ClientAlertService alerts, rw.lexora.notification.NotificationService notifications) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.alerts = alerts;
        this.notifications = notifications;
    }

    private static Item row(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new Item(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3), rs.getString(4),
                rs.getString(5), rs.getDate(6) == null ? null : rs.getDate(6).toLocalDate(), rs.getString(7), rs.getBoolean(8),
                rs.getString(9), rs.getTimestamp(10).toInstant());
    }

    // ---- staff ---------------------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<Item> forClient(UUID clientId) {
        return jdbc.query(SELECT + " where r.client_id = ? order by r.created_at desc limit 200", DocumentRequestService::row, clientId);
    }

    public Item create(UUID clientId, UUID matterId, String title, String description, LocalDate dueDate) {
        if (!Boolean.TRUE.equals(jdbc.queryForObject("select exists (select 1 from clients where id = ?)", Boolean.class, clientId))) {
            throw ApiException.notFound("Client");
        }
        if (matterId != null && !Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists (select 1 from matters where id = ? and client_id = ?)", Boolean.class, matterId, clientId))) {
            throw ApiException.badRequest("MATTER_CLIENT_MISMATCH", "That matter belongs to a different client");
        }
        if (dueDate != null && dueDate.isBefore(LocalDate.now())) {
            throw ApiException.badRequest("INVALID_DATE", "Choose a due date that is not in the past");
        }
        UUID id = jdbc.queryForObject("""
                insert into document_requests (client_id, matter_id, title, description, due_date, requested_by)
                values (?, ?, ?, ?, ?, ?) returning id
                """, UUID.class, clientId, matterId, title.trim(), description == null || description.isBlank() ? null : description.trim(),
                dueDate, CurrentUser.require().id());
        audit.record("DOCUMENT_REQUESTED", "CLIENT", clientId.toString(), Map.of("requestId", id.toString()));
        alerts.notifyClient(notifications, clientId, "DOCUMENT_REQUEST", "Your law firm asked you for a document", "/portal");
        return get(id);
    }

    public void cancel(UUID clientId, UUID requestId) {
        int n = jdbc.update("""
                update document_requests set status = 'CANCELLED', closed_at = now()
                where id = ? and client_id = ? and status in ('OPEN','SUBMITTED')
                """, requestId, clientId);
        if (n == 0) throw new ApiException(HttpStatus.CONFLICT, "NOT_OPEN", "This request is already closed");
        audit.record("DOCUMENT_REQUEST_CANCELLED", "CLIENT", clientId.toString(), Map.of("requestId", requestId.toString()));
    }

    // ---- client --------------------------------------------------------------------------------------------

    /** What the signed-in client was asked for and has not yet finished. */
    @Transactional(readOnly = true)
    public List<Item> openFor(UUID clientId) {
        return jdbc.query(SELECT + " where r.client_id = ? and r.status in ('OPEN','SUBMITTED') order by r.due_date nulls last, r.created_at",
                DocumentRequestService::row, clientId);
    }

    /** Called before a file is stored: the request must be this client's and still waiting for a file. */
    public void requireOpen(UUID clientId, UUID requestId) {
        String status = jdbc.query("select status from document_requests where id = ? and client_id = ?",
                rs -> rs.next() ? rs.getString(1) : null, requestId, clientId);
        if (status == null) throw ApiException.notFound("Request");
        if (!"OPEN".equals(status)) {
            throw new ApiException(HttpStatus.CONFLICT, "NOT_OPEN", "A document was already sent for this request");
        }
    }

    public void attach(UUID requestId, UUID uploadId) {
        jdbc.update("update portal_uploads set request_id = ? where id = ?", requestId, uploadId);
        jdbc.update("update document_requests set status = 'SUBMITTED' where id = ? and status = 'OPEN'", requestId);
    }

    /** Staff accepted the file: the request is done. */
    public void uploadAccepted(UUID uploadId) {
        jdbc.update("""
                update document_requests set status = 'FULFILLED', closed_at = now()
                where id = (select request_id from portal_uploads where id = ?) and status = 'SUBMITTED'
                """, uploadId);
    }

    /** Staff rejected the file: the client is asked again. */
    public void uploadRejected(UUID uploadId) {
        jdbc.update("""
                update document_requests set status = 'OPEN'
                where id = (select request_id from portal_uploads where id = ?) and status = 'SUBMITTED'
                """, uploadId);
    }

    private Item get(UUID id) {
        return jdbc.queryForObject(SELECT + " where r.id = ?", DocumentRequestService::row, id);
    }
}
