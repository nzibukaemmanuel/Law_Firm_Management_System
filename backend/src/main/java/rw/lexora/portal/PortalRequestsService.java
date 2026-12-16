package rw.lexora.portal;

import java.io.IOException;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import rw.lexora.audit.AuditService;
import rw.lexora.calendar.CalendarDtos.EventRequest;
import rw.lexora.calendar.CalendarService;
import rw.lexora.common.api.ApiException;
import rw.lexora.documents.DocumentService;
import rw.lexora.documents.DocumentStorage;
import rw.lexora.documents.FileValidator;
import rw.lexora.identity.security.CurrentUser;
import rw.lexora.matters.MatterAccessService;
import rw.lexora.notification.NotificationService;
import rw.lexora.portal.PortalRequestDtos.*;

/**
 * Client uploads and appointment requests. The client is always taken from the signed-in portal user. A file a client
 * sends is held in private storage and is not a firm document until staff accept it; an appointment is not on
 * the calendar until staff confirm it. Messages to staff and clients are generic: no file names or case details.
 */
@Service
@Transactional
public class PortalRequestsService {
    static final int MAX_PENDING_UPLOADS = 20;
    static final int MAX_PENDING_APPOINTMENTS = 10;

    private final JdbcTemplate jdbc;
    private final DocumentStorage storage;
    private final FileValidator validator;
    private final DocumentService documents;
    private final CalendarService calendar;
    private final MatterAccessService matters;
    private final NotificationService notifications;
    private final AuditService audit;
    private final DocumentRequestService docRequests;

    public PortalRequestsService(JdbcTemplate jdbc, DocumentStorage storage, FileValidator validator,
                                 DocumentService documents, CalendarService calendar, MatterAccessService matters,
                                 NotificationService notifications, AuditService audit, DocumentRequestService docRequests) {
        this.docRequests = docRequests;
        this.jdbc = jdbc;
        this.storage = storage;
        this.validator = validator;
        this.documents = documents;
        this.calendar = calendar;
        this.matters = matters;
        this.notifications = notifications;
        this.audit = audit;
    }

    // ---- client side ------------------------------------------------------------------------------------

    public UploadItem upload(MultipartFile file, UUID matterId, String note, UUID requestId) {
        UUID clientId = clientId();
        if (requestId != null) docRequests.requireOpen(clientId, requestId);
        if (note != null && note.length() > 500) throw ApiException.badRequest("VALIDATION_FAILED", "The note is too long");
        if (matterId != null) requireOwnMatter(clientId, matterId);
        if (count("portal_uploads", clientId) >= MAX_PENDING_UPLOADS) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_PENDING",
                    "You have several documents waiting for review. Please wait until the firm has reviewed them.");
        }
        var v = validator.validate(file);
        String key = UUID.randomUUID().toString();
        try {
            storage.store(key, v.bytes());
        } catch (IOException e) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "STORAGE_ERROR", "The file could not be stored");
        }
        UUID id = jdbc.queryForObject("""
                insert into portal_uploads (client_id, matter_id, uploaded_by, note, original_filename, content_type,
                                            size_bytes, sha256, storage_key)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?) returning id
                """, UUID.class, clientId, matterId, CurrentUser.require().id(), blank(note), v.filename(),
                v.contentType(), v.bytes().length, sha256(v.bytes()), key);
        if (requestId != null) docRequests.attach(requestId, id);
        audit.record("PORTAL_UPLOAD_RECEIVED", "PORTAL_UPLOAD", id.toString(), Map.of("sizeBytes", v.bytes().length));
        notifyStaff(matterId, "PORTAL_UPLOAD", "A client has sent a document for review");
        return upload(id);
    }

    @Transactional(readOnly = true)
    public List<UploadItem> myUploads() {
        return jdbc.query(UPLOADS + " where u.client_id = ? order by u.created_at desc limit 100", UPLOAD_ROW, clientId());
    }

    public AppointmentItem request(AppointmentRequest req) {
        UUID clientId = clientId();
        if (req.preferredStart().isBefore(Instant.now())) {
            throw ApiException.badRequest("INVALID_TIME", "Choose a time in the future");
        }
        if (req.matterId() != null) requireOwnMatter(clientId, req.matterId());
        if (count("appointment_requests", clientId) >= MAX_PENDING_APPOINTMENTS) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_PENDING",
                    "You have several requests waiting for an answer. Please wait for the firm to respond.");
        }
        UUID id = jdbc.queryForObject("""
                insert into appointment_requests (client_id, matter_id, requested_by, preferred_start, duration_minutes, topic, note)
                values (?, ?, ?, ?, ?, ?, ?) returning id
                """, UUID.class, clientId, req.matterId(), CurrentUser.require().id(),
                Timestamp.from(req.preferredStart()), req.durationMinutes(), req.topic().trim(), blank(req.note()));
        audit.record("APPOINTMENT_REQUESTED", "APPOINTMENT_REQUEST", id.toString(), null);
        notifyStaff(req.matterId(), "APPOINTMENT_REQUEST", "A client has asked for an appointment");
        return appointment(id);
    }

    @Transactional(readOnly = true)
    public List<AppointmentItem> myAppointments() {
        return jdbc.query(APPOINTMENTS + " where a.client_id = ? order by a.created_at desc limit 100", APPOINTMENT_ROW, clientId());
    }

    // ---- staff side -------------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<UploadItem> queueUploads(String status) {
        String st = status == null || status.isBlank() ? "PENDING" : status.toUpperCase();
        return jdbc.query(UPLOADS + " where u.status = ? order by u.created_at desc limit 200", UPLOAD_ROW, st).stream()
                .filter(u -> u.matterId() == null || matters.canRead(u.matterId())).toList();
    }

    public UploadItem acceptUpload(UUID id, AcceptUpload req) {
        UploadItem u = pendingUpload(id);
        UUID matterId = req.matterId() != null ? req.matterId() : u.matterId();
        UUID clientId;
        if (matterId != null) {
            matters.requireWritable(matterId);
            clientId = jdbc.queryForObject("select client_id from matters where id = ?", UUID.class, matterId);
            if (!clientId.equals(u.clientId())) {
                throw ApiException.badRequest("MATTER_CLIENT_MISMATCH", "That matter belongs to a different client");
            }
        } else {
            if (!CurrentUser.has("CLIENT_READ")) {
                throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Choose a matter to file this document under");
            }
            clientId = u.clientId();
        }
        String title = req.title() == null || req.title().isBlank() ? u.filename() : req.title().trim();
        String[] file = jdbc.queryForObject("select content_type, sha256, storage_key from portal_uploads where id = ?",
                (rs, i) -> new String[] {rs.getString(1), rs.getString(2), rs.getString(3)}, id);
        UUID docId = documents.createFromStaged(file[2], u.filename(), file[0], u.sizeBytes(), file[1], title,
                matterId, matterId == null ? clientId : null, req.categoryId(), req.confidentiality(),
                req.sharedWithClient() == null || req.sharedWithClient(), "Sent by the client through the portal");
        jdbc.update("""
                update portal_uploads set status = 'ACCEPTED', reviewed_by = ?, reviewed_at = now(), document_id = ?,
                       matter_id = ? where id = ?
                """, CurrentUser.require().id(), docId, matterId, id);
        audit.record("PORTAL_UPLOAD_ACCEPTED", "PORTAL_UPLOAD", id.toString(), Map.of("documentId", docId.toString()));
        docRequests.uploadAccepted(id);
        notifyUploader(id, "Your document was received by the firm");
        return upload(id);
    }

    public UploadItem rejectUpload(UUID id, RejectRequest req) {
        UploadItem u = pendingUpload(id);
        String key = jdbc.queryForObject("select storage_key from portal_uploads where id = ?", String.class, id);
        jdbc.update("update portal_uploads set status = 'REJECTED', reviewed_by = ?, reviewed_at = now(), review_note = ? where id = ?",
                CurrentUser.require().id(), req.reason().trim(), id);
        try {
            storage.delete(key);
        } catch (IOException e) {
            // The row says REJECTED either way; a leftover file is reported by the storage clean-up, not the user.
        }
        audit.record("PORTAL_UPLOAD_REJECTED", "PORTAL_UPLOAD", id.toString(), null);
        docRequests.uploadRejected(id);
        notifyUploader(id, "The firm could not accept a document you sent. See the portal for details.");
        return upload(id);
    }

    @Transactional(readOnly = true)
    public List<AppointmentItem> queueAppointments(String status) {
        String st = status == null || status.isBlank() ? "PENDING" : status.toUpperCase();
        return jdbc.query(APPOINTMENTS + " where a.status = ? order by a.preferred_start limit 200", APPOINTMENT_ROW, st).stream()
                .filter(a -> a.matterId() == null || matters.canRead(a.matterId())).toList();
    }

    public AppointmentItem confirm(UUID id, ConfirmAppointment req) {
        AppointmentItem a = pendingAppointment(id);
        Instant start = req.startsAt() != null ? req.startsAt() : a.preferredStart();
        if (start.isBefore(Instant.now())) throw ApiException.badRequest("INVALID_TIME", "Choose a time in the future");
        int minutes = req.durationMinutes() != null ? req.durationMinutes() : a.durationMinutes();
        var event = calendar.create(new EventRequest("APPOINTMENT", "Client appointment", a.topic(), a.matterId(),
                a.clientId(), start, start.plus(Duration.ofMinutes(minutes)), req.location(), null, req.attendeeIds()));
        jdbc.update("""
                update appointment_requests set status = 'CONFIRMED', handled_by = ?, handled_at = now(), response_note = ?,
                       event_id = ?, preferred_start = ? where id = ?
                """, CurrentUser.require().id(), blank(req.responseNote()), event.id(), Timestamp.from(start), id);
        audit.record("APPOINTMENT_CONFIRMED", "APPOINTMENT_REQUEST", id.toString(), null);
        notifyRequester(id, "Your appointment request has been confirmed. See the portal for the time.");
        return appointment(id);
    }

    public AppointmentItem decline(UUID id, DeclineAppointment req) {
        AppointmentItem a = pendingAppointment(id);
        if (a.matterId() != null) matters.requireWritable(a.matterId());
        jdbc.update("update appointment_requests set status = 'DECLINED', handled_by = ?, handled_at = now(), response_note = ? where id = ?",
                CurrentUser.require().id(), req.reason().trim(), id);
        audit.record("APPOINTMENT_DECLINED", "APPOINTMENT_REQUEST", id.toString(), null);
        notifyRequester(id, "The firm has answered your appointment request. See the portal for details.");
        return appointment(id);
    }

    // ---- helpers ----------------------------------------------------------------------------------------

    private static final String UPLOADS = """
            select u.id, u.client_id, coalesce(c.company_name, trim(coalesce(c.first_name,'') || ' ' || coalesce(c.last_name,''))),
                   u.matter_id, m.reference, u.original_filename, u.size_bytes, u.note, u.status, u.review_note,
                   u.document_id, u.created_at
            from portal_uploads u join clients c on c.id = u.client_id left join matters m on m.id = u.matter_id
            """;
    private static final RowMapper<UploadItem> UPLOAD_ROW = (rs, i) -> new UploadItem(rs.getObject(1, UUID.class),
            rs.getObject(2, UUID.class), rs.getString(3), rs.getObject(4, UUID.class), rs.getString(5), rs.getString(6),
            rs.getLong(7), rs.getString(8), rs.getString(9), rs.getString(10), rs.getObject(11, UUID.class),
            rs.getTimestamp(12).toInstant());

    private static final String APPOINTMENTS = """
            select a.id, a.client_id, coalesce(c.company_name, trim(coalesce(c.first_name,'') || ' ' || coalesce(c.last_name,''))),
                   a.matter_id, m.reference, a.preferred_start, a.duration_minutes, a.topic, a.note, a.status,
                   a.response_note, a.event_id, a.created_at
            from appointment_requests a join clients c on c.id = a.client_id left join matters m on m.id = a.matter_id
            """;
    private static final RowMapper<AppointmentItem> APPOINTMENT_ROW = (rs, i) -> new AppointmentItem(rs.getObject(1, UUID.class),
            rs.getObject(2, UUID.class), rs.getString(3), rs.getObject(4, UUID.class), rs.getString(5),
            rs.getTimestamp(6).toInstant(), rs.getInt(7), rs.getString(8), rs.getString(9), rs.getString(10),
            rs.getString(11), rs.getObject(12, UUID.class), rs.getTimestamp(13).toInstant());

    private UploadItem upload(UUID id) {
        return jdbc.queryForObject(UPLOADS + " where u.id = ?", UPLOAD_ROW, id);
    }

    private AppointmentItem appointment(UUID id) {
        return jdbc.queryForObject(APPOINTMENTS + " where a.id = ?", APPOINTMENT_ROW, id);
    }

    /** Pending, and visible to this member of staff. Anything else looks like it does not exist. */
    private UploadItem pendingUpload(UUID id) {
        UploadItem u = jdbc.query(UPLOADS + " where u.id = ? for update of u", UPLOAD_ROW, id).stream().findFirst()
                .filter(x -> x.matterId() == null || matters.canRead(x.matterId()))
                .orElseThrow(() -> ApiException.notFound("Upload"));
        if (!"PENDING".equals(u.status())) throw ApiException.conflict("This document has already been reviewed");
        return u;
    }

    private AppointmentItem pendingAppointment(UUID id) {
        AppointmentItem a = jdbc.query(APPOINTMENTS + " where a.id = ? for update of a", APPOINTMENT_ROW, id).stream().findFirst()
                .filter(x -> x.matterId() == null || matters.canRead(x.matterId()))
                .orElseThrow(() -> ApiException.notFound("Appointment request"));
        if (!"PENDING".equals(a.status())) throw ApiException.conflict("This request has already been answered");
        return a;
    }

    private UUID clientId() {
        return jdbc.query("select client_id from client_users where user_id = ?", (rs, i) -> rs.getObject(1, UUID.class),
                CurrentUser.require().id()).stream().findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.FORBIDDEN, "NOT_A_PORTAL_USER", "No client account is linked to this login"));
    }

    private void requireOwnMatter(UUID clientId, UUID matterId) {
        Boolean ok = jdbc.queryForObject("select exists (select 1 from matters where id = ? and client_id = ?)",
                Boolean.class, matterId, clientId);
        if (!Boolean.TRUE.equals(ok)) throw ApiException.notFound("Matter");
    }

    private int count(String table, UUID clientId) {
        Integer n = jdbc.queryForObject("select count(*) from " + table + " where client_id = ? and status = 'PENDING'",
                Integer.class, clientId);
        return n == null ? 0 : n;
    }

    /** Tells the lawyers on the matter, or, with no matter, everyone who manages portal requests. */
    private void notifyStaff(UUID matterId, String kind, String title) {
        List<UUID> people = matterId != null
                ? jdbc.query("select user_id from matter_assignments where matter_id = ?", (rs, i) -> rs.getObject(1, UUID.class), matterId)
                : jdbc.query("""
                        select distinct u.id from users u join user_roles ur on ur.user_id = u.id
                        join role_permissions rp on rp.role_id = ur.role_id join permissions p on p.id = rp.permission_id
                        where p.code = 'PORTAL_MANAGE' and u.status = 'ACTIVE'
                        """, (rs, i) -> rs.getObject(1, UUID.class));
        people.forEach(p -> notifications.create(p, kind, title, "/portal-requests"));
    }

    private void notifyUploader(UUID uploadId, String title) {
        jdbc.query("select uploaded_by from portal_uploads where id = ?",
                rs -> { notifications.create(rs.getObject(1, UUID.class), "PORTAL_UPLOAD_REVIEWED", title, "/portal"); }, uploadId);
    }

    private void notifyRequester(UUID requestId, String title) {
        jdbc.query("select requested_by from appointment_requests where id = ?",
                rs -> { notifications.create(rs.getObject(1, UUID.class), "APPOINTMENT_ANSWERED", title, "/portal"); }, requestId);
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
