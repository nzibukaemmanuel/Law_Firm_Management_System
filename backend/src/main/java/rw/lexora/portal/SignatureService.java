package rw.lexora.portal;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import rw.lexora.audit.AuditService;
import rw.lexora.common.api.ApiException;
import rw.lexora.documents.DocumentService.FileContent;
import rw.lexora.documents.DocumentStorage;
import rw.lexora.identity.security.CurrentUser;
import rw.lexora.matters.MatterAccessService;
import rw.lexora.notification.NotificationService;

/**
 * Online acceptance of a document. The client types their name and confirms; the firm keeps who, when, from which
 * address, the exact version and its checksum. This is a simple electronic acceptance, not a qualified electronic
 * signature, and the screens say so.
 */
@Service
@Transactional
public class SignatureService {
    public record Item(UUID id, UUID documentId, String documentTitle, int versionNo, String message, String status, String requestedBy,
                       Instant createdAt, String signedName, Instant signedAt, String declineReason, String sha256) {}

    public record Candidate(UUID id, String title, String matterReference) {}

    private static final String SELECT = """
            select s.id, s.document_id, d.title, s.version_no, s.message, s.status, u.full_name, s.created_at,
                   s.signed_name, s.signed_at, s.decline_reason, s.sha256, d.matter_id
            from signature_requests s join documents d on d.id = s.document_id left join users u on u.id = s.requested_by
            """;

    private final JdbcTemplate jdbc;
    private final DocumentStorage storage;
    private final MatterAccessService matters;
    private final NotificationService notifications;
    private final AuditService audit;

    public SignatureService(JdbcTemplate jdbc, DocumentStorage storage, MatterAccessService matters,
                            NotificationService notifications, AuditService audit) {
        this.jdbc = jdbc;
        this.storage = storage;
        this.matters = matters;
        this.notifications = notifications;
        this.audit = audit;
    }

    private record Row(Item item, UUID matterId) {}

    private static Row row(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new Row(new Item(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3), rs.getInt(4), rs.getString(5),
                rs.getString(6), rs.getString(7), rs.getTimestamp(8).toInstant(), rs.getString(9),
                rs.getTimestamp(10) == null ? null : rs.getTimestamp(10).toInstant(), rs.getString(11), rs.getString(12)),
                rs.getObject(13, UUID.class));
    }

    private static final String OWN_DOC = """
            d.shared_with_client and d.status = 'ACTIVE' and d.confidentiality <> 'HIGHLY_CONFIDENTIAL'
              and (d.client_id = ? or d.matter_id in (select id from matters where client_id = ?))
            """;

    // ---- staff ---------------------------------------------------------------------------------------------

    /** Documents already shared with the client, which staff may ask them to accept. */
    @Transactional(readOnly = true)
    public List<Candidate> candidates(UUID clientId) {
        return jdbc.query("""
                select d.id, d.title, m.reference, d.matter_id from documents d left join matters m on m.id = d.matter_id
                where """ + " " + OWN_DOC + " order by d.updated_at desc limit 200", (rs, i) -> new Object[]{
                new Candidate(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3)), rs.getObject(4, UUID.class)}, clientId, clientId)
                .stream().filter(o -> o[1] == null || matters.canRead((UUID) o[1])).map(o -> (Candidate) o[0]).toList();
    }

    @Transactional(readOnly = true)
    public List<Item> forClient(UUID clientId) {
        return jdbc.query(SELECT + " where s.client_id = ? order by s.created_at desc limit 200", SignatureService::row, clientId)
                .stream().filter(r -> r.matterId() == null || matters.canRead(r.matterId())).map(Row::item).toList();
    }

    public Item request(UUID clientId, UUID documentId, String message) {
        var doc = jdbc.query("""
                select d.current_version_no, v.sha256, d.matter_id from documents d
                join document_versions v on v.document_id = d.id and v.version_no = d.current_version_no
                where d.id = ? and v.scan_status <> 'QUARANTINED' and """ + " " + OWN_DOC,
                (rs, i) -> new Object[]{rs.getInt(1), rs.getString(2), rs.getObject(3, UUID.class)}, documentId, clientId, clientId)
                .stream().findFirst().orElseThrow(() -> ApiException.badRequest("DOCUMENT_NOT_SHARED",
                        "Share the document with the client first, then ask them to accept it"));
        if (doc[2] != null) matters.requireWritable((UUID) doc[2]);
        UUID id;
        try {
            id = jdbc.queryForObject("""
                    insert into signature_requests (client_id, document_id, version_no, sha256, message, requested_by)
                    values (?, ?, ?, ?, ?, ?) returning id
                    """, UUID.class, clientId, documentId, doc[0], doc[1], blank(message), CurrentUser.require().id());
        } catch (DuplicateKeyException e) {
            throw new ApiException(HttpStatus.CONFLICT, "ALREADY_PENDING", "The client is already being asked to accept this document");
        }
        audit.record("SIGNATURE_REQUESTED", "DOCUMENT", documentId.toString(), Map.of("requestId", id.toString(), "clientId", clientId.toString()));
        jdbc.query("select user_id from client_users where client_id = ?", rs -> {
            notifications.create(rs.getObject(1, UUID.class), "SIGNATURE_REQUEST", "Your law firm asked you to accept a document", "/portal");
        }, clientId);
        return get(id);
    }

    public void cancel(UUID clientId, UUID id) {
        int n = jdbc.update("update signature_requests set status = 'CANCELLED' where id = ? and client_id = ? and status = 'PENDING'", id, clientId);
        if (n == 0) throw ApiException.notFound("Request");
        audit.record("SIGNATURE_CANCELLED", "CLIENT", clientId.toString(), Map.of("requestId", id.toString()));
    }

    // ---- client --------------------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<Item> mine(UUID clientId) {
        return jdbc.query(SELECT + " where s.client_id = ? and s.status <> 'CANCELLED' order by (s.status = 'PENDING') desc, s.created_at desc limit 100",
                SignatureService::row, clientId).stream().map(Row::item).toList();
    }

    /** The exact version the firm asked the client to accept, whatever the document says today. */
    @Transactional(readOnly = true)
    public FileContent document(UUID clientId, UUID id) {
        var row = jdbc.query("""
                select v.storage_key, v.original_filename, v.content_type, v.size_bytes
                from signature_requests s join document_versions v on v.document_id = s.document_id and v.version_no = s.version_no
                where s.id = ? and s.client_id = ? and s.status <> 'CANCELLED' and v.scan_status <> 'QUARANTINED'
                """, (rs, i) -> new Object[]{rs.getString(1), rs.getString(2), rs.getString(3), rs.getLong(4)}, id, clientId)
                .stream().findFirst().orElseThrow(() -> ApiException.notFound("Document"));
        try {
            return new FileContent((String) row[1], (String) row[2], (long) row[3], storage.open((String) row[0]));
        } catch (IOException e) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "STORAGE_ERROR", "The file is currently unavailable");
        }
    }

    public Item sign(UUID clientId, UUID id, String typedName) {
        Pending p = pending(clientId, id);
        String current = jdbc.query("select sha256 from document_versions where document_id = ? and version_no = ?",
                rs -> rs.next() ? rs.getString(1) : null, p.documentId, p.versionNo);
        if (!p.sha256.equals(current)) {
            throw new ApiException(HttpStatus.CONFLICT, "DOCUMENT_CHANGED", "This document changed after it was sent to you. Please ask your law firm to send it again.");
        }
        String ip = null, agent = null;
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes a) {
            HttpServletRequest r = a.getRequest();
            ip = r.getRemoteAddr();
            agent = r.getHeader("User-Agent");
            if (agent != null && agent.length() > 300) agent = agent.substring(0, 300);
        }
        jdbc.update("""
                update signature_requests set status = 'SIGNED', signed_by = ?, signed_name = ?, signed_at = now(), signed_ip = ?, signed_agent = ?
                where id = ?
                """, CurrentUser.require().id(), typedName.trim(), ip, agent, id);
        audit.record("DOCUMENT_ACCEPTED_ONLINE", "DOCUMENT", p.documentId.toString(),
                Map.of("requestId", id.toString(), "versionNo", p.versionNo, "sha256", p.sha256));
        notifications.create(p.requestedBy, "SIGNATURE_DONE", "A client accepted a document", "/clients/" + clientId);
        return get(id);
    }

    public Item decline(UUID clientId, UUID id, String reason) {
        Pending p = pending(clientId, id);
        jdbc.update("update signature_requests set status = 'DECLINED', signed_by = ?, decline_reason = ?, signed_at = now() where id = ?",
                CurrentUser.require().id(), reason.trim(), id);
        audit.record("DOCUMENT_ACCEPTANCE_DECLINED", "DOCUMENT", p.documentId.toString(), Map.of("requestId", id.toString()));
        notifications.create(p.requestedBy, "SIGNATURE_DECLINED", "A client declined to accept a document", "/clients/" + clientId);
        return get(id);
    }

    private record Pending(UUID documentId, int versionNo, String sha256, UUID requestedBy) {}

    private Pending pending(UUID clientId, UUID id) {
        var rows = jdbc.query("select document_id, version_no, sha256, requested_by, status from signature_requests where id = ? and client_id = ? for update",
                (rs, i) -> new Object[]{new Pending(rs.getObject(1, UUID.class), rs.getInt(2), rs.getString(3), rs.getObject(4, UUID.class)), rs.getString(5)}, id, clientId);
        if (rows.isEmpty() || "CANCELLED".equals(rows.get(0)[1])) throw ApiException.notFound("Request");
        if (!"PENDING".equals(rows.get(0)[1])) throw new ApiException(HttpStatus.CONFLICT, "NOT_PENDING", "This request has already been answered");
        return (Pending) rows.get(0)[0];
    }

    private Item get(UUID id) {
        return jdbc.queryForObject(SELECT + " where s.id = ?", (rs, i) -> row(rs, i).item(), id);
    }

    private static String blank(String s) { return s == null || s.isBlank() ? null : s.trim(); }
}
