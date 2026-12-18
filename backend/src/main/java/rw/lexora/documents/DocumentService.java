package rw.lexora.documents;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.multipart.MultipartFile;
import rw.lexora.audit.AuditService;
import rw.lexora.common.api.ApiException;
import rw.lexora.documents.DocumentDtos.*;
import rw.lexora.identity.security.CurrentUser;
import rw.lexora.matters.MatterAccessService;

/**
 * Access rules (enforced here, never in the UI):
 * <ul>
 *   <li>DOCUMENT_READ plus access to the owning matter (assignment, or MATTER_READ_ALL) or, for client-level
 *       documents, CLIENT_READ</li>
 *   <li>HIGHLY_CONFIDENTIAL additionally requires being the uploader, the matter's lead lawyer, or an explicit grant,
 *       so even firm-wide readers such as the managing partner need a grant</li>
 *   <li>every view, download, upload, share and permission change is written to the document access log</li>
 * </ul>
 * Documents the user may not open are reported as "not found".
 */
@Service
@Transactional
public class DocumentService {
    private static final String DOCUMENT = "DOCUMENT";

    private record Doc(UUID id, String title, String description, UUID matterId, UUID clientId, UUID categoryId,
                       Confidentiality confidentiality, String status, int currentVersionNo, boolean shared,
                       UUID policyId, LocalDate retentionUntil, UUID createdBy, Instant createdAt, Instant updatedAt) {}

    public record FileContent(String filename, String contentType, long size, InputStream stream) {}

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;
    private final DocumentStorage storage;
    private final FileValidator validator;
    private final MatterAccessService matterAccess;
    private final AuditService audit;
    private final rw.lexora.portal.ClientAlertService alerts;
    private final rw.lexora.notification.NotificationService notifications;

    public DocumentService(JdbcTemplate jdbc, NamedParameterJdbcTemplate named, DocumentStorage storage,
                           FileValidator validator, MatterAccessService matterAccess, AuditService audit,
                           rw.lexora.portal.ClientAlertService alerts, rw.lexora.notification.NotificationService notifications) {
        this.alerts = alerts;
        this.notifications = notifications;
        this.jdbc = jdbc;
        this.named = named;
        this.storage = storage;
        this.validator = validator;
        this.matterAccess = matterAccess;
        this.audit = audit;
    }

    // ---- queries -------------------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public Page<DocumentSummary> search(UUID matterId, UUID clientId, String q, boolean includeArchived,
                                        int page, int size) {
        int pageSize = Math.min(100, Math.max(1, size));
        int pageNo = Math.max(0, page);
        var p = new MapSqlParameterSource()
                .addValue("matter", matterId, Types.OTHER).addValue("client", clientId, Types.OTHER)
                .addValue("q", q == null || q.isBlank() ? null
                        : "%" + q.trim().toLowerCase().replace("%", "").replace("_", "") + "%", Types.VARCHAR)
                .addValue("archived", includeArchived)
                .addValue("all", matterAccess.canReadAll())
                .addValue("clientRead", CurrentUser.has("CLIENT_READ"))
                .addValue("uid", CurrentUser.require().id())
                .addValue("limit", pageSize).addValue("offset", (long) pageNo * pageSize);
        String sql = """
                select d.id, d.title, d.matter_id, m.reference as matter_reference, d.client_id, c.name as category,
                       d.confidentiality, d.status, d.current_version_no, v.original_filename, v.content_type,
                       v.size_bytes, d.shared_with_client, u.full_name as uploader, d.updated_at,
                       count(*) over() as total
                from documents d
                join document_versions v on v.document_id = d.id and v.version_no = d.current_version_no
                join users u on u.id = d.created_by
                left join matters m on m.id = d.matter_id
                left join document_categories c on c.id = d.category_id
                where (:archived = true or d.status = 'ACTIVE')
                  and (cast(:matter as uuid) is null or d.matter_id = cast(:matter as uuid))
                  and (cast(:client as uuid) is null or d.client_id = cast(:client as uuid))
                  and (cast(:q as varchar) is null or lower(d.title) like cast(:q as varchar))
                  and ((d.matter_id is not null and (:all = true or exists (select 1 from matter_assignments a
                           where a.matter_id = d.matter_id and a.user_id = :uid)))
                       or (d.matter_id is null and :clientRead = true))
                  and (d.confidentiality <> 'HIGHLY_CONFIDENTIAL' or d.created_by = :uid
                       or exists (select 1 from matter_assignments l where l.matter_id = d.matter_id
                                  and l.user_id = :uid and l.role = 'LEAD')
                       or exists (select 1 from document_permissions g where g.document_id = d.id and g.user_id = :uid))
                order by d.updated_at desc limit :limit offset :offset
                """;
        long[] total = {0};
        List<DocumentSummary> rows = named.query(sql, p, (rs, i) -> {
            total[0] = rs.getLong("total");
            return new DocumentSummary(rs.getObject("id", UUID.class), rs.getString("title"),
                    rs.getObject("matter_id", UUID.class), rs.getString("matter_reference"),
                    rs.getObject("client_id", UUID.class), rs.getString("category"),
                    Confidentiality.valueOf(rs.getString("confidentiality")), rs.getString("status"),
                    rs.getInt("current_version_no"), rs.getString("original_filename"), rs.getString("content_type"),
                    rs.getLong("size_bytes"), rs.getBoolean("shared_with_client"), rs.getString("uploader"),
                    rs.getTimestamp("updated_at").toInstant());
        });
        return new PageImpl<>(rows, PageRequest.of(pageNo, pageSize), total[0]);
    }

    @Transactional(readOnly = true)
    public DocumentDetail get(UUID id) {
        Doc d = readable(id);
        boolean manage = canManagePermissions(d);
        return detail(d, manage);
    }

    @Transactional(readOnly = true)
    public List<AccessLogEntry> accessLog(UUID id) {
        Doc d = readable(id);
        if (!canManagePermissions(d) && !CurrentUser.has("AUDIT_READ")) throw forbidden("You may not view the access log");
        return jdbc.query("""
                select l.action, l.version_no, u.full_name, l.ip_address, l.occurred_at
                from document_access_log l left join users u on u.id = l.user_id
                where l.document_id = ? order by l.occurred_at desc limit 200
                """, (rs, i) -> new AccessLogEntry(rs.getString(1), (Integer) rs.getObject(2), rs.getString(3),
                rs.getString(4), rs.getTimestamp(5).toInstant()), id);
    }

    // ---- commands ------------------------------------------------------------------------------------------

    public DocumentDetail upload(MultipartFile file, String title, UUID matterId, UUID clientId, UUID categoryId,
                                 Confidentiality confidentiality, String description) {
        if ((matterId == null) == (clientId == null)) {
            throw ApiException.badRequest("TARGET_REQUIRED", "Provide exactly one of matterId or clientId");
        }
        if (title == null || title.isBlank() || title.length() > 250) {
            throw ApiException.badRequest("VALIDATION_FAILED", "A title of up to 250 characters is required");
        }
        UUID clientForMatter = null;
        if (matterId != null) {
            matterAccess.requireWritable(matterId);
            clientForMatter = jdbc.queryForObject("select client_id from matters where id = ?", UUID.class, matterId);
        } else {
            if (!CurrentUser.has("CLIENT_READ")) throw forbidden("You may not add documents for this client");
            Integer n = jdbc.queryForObject("select count(*) from clients where id = ?", Integer.class, clientId);
            if (n == null || n == 0) throw ApiException.notFound("Client");
        }
        if (categoryId != null) requireCategory(categoryId);
        var v = validator.validate(file);
        UUID id = UUID.randomUUID();
        UUID me = CurrentUser.require().id();
        jdbc.update("""
                insert into documents (id, title, description, matter_id, client_id, category_id, confidentiality,
                                       created_by)
                values (?, ?, ?, ?, ?, ?, ?, ?)
                """, id, title.trim(), blank(description), matterId, matterId != null ? clientForMatter : clientId,
                categoryId, (confidentiality == null ? Confidentiality.INTERNAL : confidentiality).name(), me);
        storeVersion(id, 1, v, "Initial upload", me);
        log(id, 1, "UPLOAD");
        audit.record("DOCUMENT_UPLOADED", DOCUMENT, id.toString(),
                Map.of("sizeBytes", v.bytes().length, "confidentiality",
                        (confidentiality == null ? Confidentiality.INTERNAL : confidentiality).name()));
        return detail(load(id), true);
    }

    /**
     * Turns a file that a client sent (already validated and held in private storage) into a normal document.
     * The caller has checked that the current user may write to the matter, or read the client.
     */
    public UUID createFromStaged(String storageKey, String filename, String contentType, long size, String sha256,
                                 String title, UUID matterId, UUID clientId, UUID categoryId,
                                 Confidentiality confidentiality, boolean sharedWithClient, String comment) {
        if (categoryId != null) requireCategory(categoryId);
        UUID id = UUID.randomUUID();
        UUID me = CurrentUser.require().id();
        jdbc.update("""
                insert into documents (id, title, matter_id, client_id, category_id, confidentiality, shared_with_client,
                                       created_by)
                values (?, ?, ?, ?, ?, ?, ?, ?)
                """, id, title, matterId, clientId, categoryId,
                (confidentiality == null ? Confidentiality.GENERAL : confidentiality).name(), sharedWithClient, me);
        jdbc.update("""
                insert into document_versions (document_id, version_no, storage_key, original_filename, content_type,
                                               size_bytes, sha256, comment, uploaded_by)
                values (?, 1, ?, ?, ?, ?, ?, ?, ?)
                """, id, storageKey, filename, contentType, size, sha256, comment, me);
        log(id, 1, "UPLOAD");
        audit.record("DOCUMENT_UPLOADED", DOCUMENT, id.toString(), Map.of("sizeBytes", size, "source", "CLIENT_PORTAL"));
        return id;
    }

    public DocumentDetail addVersion(UUID id, MultipartFile file, String comment) {
        Doc d = writable(id);
        if ("ARCHIVED".equals(d.status())) throw ApiException.conflict("Archived documents cannot receive new versions");
        var v = validator.validate(file);
        // lock the row so concurrent uploads cannot take the same version number
        Integer current = jdbc.queryForObject("select current_version_no from documents where id = ? for update",
                Integer.class, id);
        String same = jdbc.query("select sha256 from document_versions where document_id = ? and version_no = ?",
                rs -> rs.next() ? rs.getString(1) : null, id, current);
        if (same != null && same.equals(sha256(v.bytes()))) {
            throw ApiException.conflict("This file is identical to the current version (v" + current + "), so no new version was added");
        }
        int next = (current == null ? 0 : current) + 1;
        storeVersion(id, next, v, blank(comment), CurrentUser.require().id());
        jdbc.update("update documents set current_version_no = ?, updated_at = now() where id = ?", next, id);
        log(id, next, "NEW_VERSION");
        audit.record("DOCUMENT_VERSION_ADDED", DOCUMENT, id.toString(), Map.of("version", next));
        return detail(load(id), canManagePermissions(load(id)));
    }

    /**
     * Makes an earlier version the current one again by adding it as a new version (nothing is rewritten or removed, so the
     * history still shows what happened). A version found to contain malware cannot be restored.
     */
    public DocumentDetail restoreVersion(UUID id, int versionNo, String comment) {
        Doc d = writable(id);
        if ("ARCHIVED".equals(d.status())) throw ApiException.conflict("Archived documents cannot receive new versions");
        Integer current = jdbc.queryForObject("select current_version_no from documents where id = ? for update", Integer.class, id);
        if (current != null && current == versionNo) throw ApiException.conflict("Version " + versionNo + " is already the current version");
        var row = jdbc.query("""
                select storage_key, original_filename, content_type, size_bytes, sha256, scan_status, scan_signature
                from document_versions where document_id = ? and version_no = ?
                """, rs -> rs.next() ? new String[]{rs.getString(1), rs.getString(2), rs.getString(3), String.valueOf(rs.getLong(4)),
                rs.getString(5), rs.getString(6), rs.getString(7)} : null, id, versionNo);
        if (row == null) throw ApiException.notFound("Document version");
        if ("QUARANTINED".equals(row[5])) {
            throw new ApiException(HttpStatus.LOCKED, "FILE_QUARANTINED", "That version was found to contain malware and cannot be restored");
        }
        String key = UUID.randomUUID().toString();
        try (var in = storage.open(row[0])) {
            storage.store(key, in.readAllBytes());
        } catch (IOException e) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "STORAGE_ERROR", "The file is currently unavailable");
        }
        int next = (current == null ? 0 : current) + 1;
        String why = blank(comment);
        jdbc.update("""
                insert into document_versions (document_id, version_no, storage_key, original_filename, content_type,
                                               size_bytes, sha256, comment, uploaded_by, scan_status, scanned_at)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, case when ? = 'CLEAN' then now() else null end)
                """, id, next, key, row[1], row[2], Long.parseLong(row[3]), row[4],
                why != null ? why : "Restored from version " + versionNo, CurrentUser.require().id(), row[5], row[5]);
        jdbc.update("update documents set current_version_no = ?, updated_at = now() where id = ?", next, id);
        log(id, next, "RESTORE_VERSION");
        audit.record("DOCUMENT_VERSION_RESTORED", DOCUMENT, id.toString(), Map.of("from", versionNo, "version", next));
        return detail(load(id), canManagePermissions(load(id)));
    }

    public DocumentDetail update(UUID id, UpdateRequest req) {
        Doc d = writable(id);
        if (req.confidentiality() != d.confidentiality() && !canManagePermissions(d)) {
            throw forbidden("Only the uploader or lead lawyer may change confidentiality");
        }
        if (req.categoryId() != null) requireCategory(req.categoryId());
        LocalDate until = d.retentionUntil();
        UUID policy = req.retentionPolicyId();
        if (!java.util.Objects.equals(policy, d.policyId()) && Boolean.TRUE.equals(jdbc.queryForObject("select legal_hold from documents where id = ?", Boolean.class, id))) {
            throw new ApiException(HttpStatus.CONFLICT, "LEGAL_HOLD", "This document is on legal hold; its retention cannot be changed until the hold is released");
        }
        if (policy != null) {
            Integer years = jdbc.query("select retention_years from retention_policies where id = ? and active",
                    rs -> rs.next() ? rs.getInt(1) : null, policy);
            if (years == null) throw ApiException.badRequest("INVALID_POLICY", "Unknown retention policy");
            until = d.createdAt().atZone(java.time.ZoneOffset.UTC).toLocalDate().plusYears(years);
        } else {
            until = null;
        }
        jdbc.update("""
                update documents set title = ?, description = ?, category_id = ?, confidentiality = ?,
                       retention_policy_id = ?, retention_until = ?, updated_at = now() where id = ?
                """, req.title().trim(), blank(req.description()), req.categoryId(), req.confidentiality().name(),
                policy, until, id);
        audit.record("DOCUMENT_UPDATED", DOCUMENT, id.toString(), Map.of("confidentiality", req.confidentiality().name()));
        return detail(load(id), canManagePermissions(load(id)));
    }

    public DocumentDetail share(UUID id, boolean shared) {
        Doc d = writable(id);
        if (!CurrentUser.has("DOCUMENT_SHARE")) throw forbidden("You may not share documents with clients");
        if (shared && d.confidentiality() == Confidentiality.HIGHLY_CONFIDENTIAL) {
            throw ApiException.conflict("Highly confidential documents cannot be shared with the client portal");
        }
        jdbc.update("update documents set shared_with_client = ?, updated_at = now() where id = ?", shared, id);
        log(id, null, shared ? "SHARE" : "UNSHARE");
        audit.record(shared ? "DOCUMENT_SHARED" : "DOCUMENT_UNSHARED", DOCUMENT, id.toString(), null);
        if (shared && !d.shared()) {
            UUID clientId = jdbc.query("""
                    select coalesce(d.client_id, m.client_id) from documents d left join matters m on m.id = d.matter_id
                    where d.id = ?
                    """, rs -> rs.next() ? rs.getObject(1, UUID.class) : null, id);
            if (clientId != null) {
                alerts.notifyClient(notifications, clientId, "DOCUMENT_SHARED", "Your law firm shared a document with you", "/portal");
            }
        }
        return detail(load(id), canManagePermissions(d));
    }

    public DocumentDetail archive(UUID id) {
        Doc d = writable(id);
        jdbc.update("update documents set status = 'ARCHIVED', archived_at = now(), updated_at = now() where id = ?", id);
        log(id, null, "ARCHIVE");
        audit.record("DOCUMENT_ARCHIVED", DOCUMENT, id.toString(), null);
        return detail(load(id), canManagePermissions(d));
    }

    public DocumentDetail setPermissions(UUID id, List<UUID> userIds) {
        Doc d = readable(id);
        if (!canManagePermissions(d)) throw forbidden("Only the uploader or lead lawyer may grant access");
        List<UUID> ids = userIds.stream().filter(Objects::nonNull).distinct().toList();
        for (UUID u : ids) {
            Integer ok = jdbc.queryForObject("select count(*) from users where id = ? and status = 'ACTIVE'",
                    Integer.class, u);
            if (ok == null || ok == 0) throw ApiException.badRequest("INVALID_USER", "Unknown or inactive user");
        }
        jdbc.update("delete from document_permissions where document_id = ?", id);
        UUID me = CurrentUser.require().id();
        for (UUID u : ids) {
            jdbc.update("insert into document_permissions (document_id, user_id, granted_by) values (?, ?, ?)", id, u, me);
        }
        log(id, null, "PERMISSIONS");
        audit.record("DOCUMENT_PERMISSIONS_CHANGED", DOCUMENT, id.toString(), Map.of("grantedCount", ids.size()));
        return detail(load(id), true);
    }

    /** Opens a stored version for download/preview; the access is logged before any byte is streamed. */
    public FileContent open(UUID id, Integer versionNo, boolean inline) {
        Doc d = readable(id);
        int version = versionNo == null ? d.currentVersionNo() : versionNo;
        var row = jdbc.query("""
                select storage_key, original_filename, content_type, size_bytes, scan_status from document_versions
                where document_id = ? and version_no = ?
                """, rs -> rs.next() ? new String[]{rs.getString(1), rs.getString(2), rs.getString(3),
                String.valueOf(rs.getLong(4)), rs.getString(5)} : null, id, version);
        if (row == null) throw ApiException.notFound("Document version");
        if ("QUARANTINED".equals(row[4])) {
            throw new ApiException(HttpStatus.LOCKED, "FILE_QUARANTINED",
                    "This file was found to contain malware and has been quarantined. Contact an administrator.");
        }
        if (d.confidentiality() == Confidentiality.HIGHLY_CONFIDENTIAL && !hasDirectConfidentialAccess(d)) {
            audit.record("DOCUMENT_CONFIDENTIAL_OVERRIDE", DOCUMENT, id.toString(), Map.of("version", version));
        }
        log(id, version, inline ? "VIEW" : "DOWNLOAD");
        audit.record(inline ? "DOCUMENT_VIEWED" : "DOCUMENT_DOWNLOADED", DOCUMENT, id.toString(), Map.of("version", version));
        try {
            return new FileContent(row[1], row[2], Long.parseLong(row[3]), storage.open(row[0]));
        } catch (IOException e) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "STORAGE_ERROR", "The file is currently unavailable");
        }
    }

    // ---- reference data ------------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<CategoryDto> categories() {
        return jdbc.query("select id, code, name from document_categories where active order by sort_order, name",
                (rs, i) -> new CategoryDto(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3)));
    }

    @Transactional(readOnly = true)
    public List<PolicyDto> policies() {
        return jdbc.query("select id, code, name, retention_years, description from retention_policies where active order by name",
                (rs, i) -> new PolicyDto(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getInt(4),
                        rs.getString(5)));
    }

    public PolicyDto addPolicy(PolicyRequest req) {
        Integer exists = jdbc.queryForObject("select count(*) from retention_policies where code = ? or lower(name) = lower(?)",
                Integer.class, req.code(), req.name());
        if (exists != null && exists > 0) throw ApiException.conflict("A policy with this code or name already exists");
        UUID id = UUID.randomUUID();
        jdbc.update("insert into retention_policies (id, code, name, retention_years, description) values (?, ?, ?, ?, ?)",
                id, req.code(), req.name().trim(), req.retentionYears(), blank(req.description()));
        audit.record("RETENTION_POLICY_CREATED", "RETENTION_POLICY", id.toString(), Map.of("code", req.code()));
        return new PolicyDto(id, req.code(), req.name().trim(), req.retentionYears(), blank(req.description()));
    }

    // ---- internals -----------------------------------------------------------------------------------------

    private Doc load(UUID id) {
        return jdbc.query("""
                select id, title, description, matter_id, client_id, category_id, confidentiality, status,
                       current_version_no, shared_with_client, retention_policy_id, retention_until, created_by,
                       created_at, updated_at from documents where id = ?
                """, rs -> {
            if (!rs.next()) throw ApiException.notFound("Document");
            var until = rs.getDate("retention_until");
            return new Doc(rs.getObject("id", UUID.class), rs.getString("title"), rs.getString("description"),
                    rs.getObject("matter_id", UUID.class), rs.getObject("client_id", UUID.class),
                    rs.getObject("category_id", UUID.class), Confidentiality.valueOf(rs.getString("confidentiality")),
                    rs.getString("status"), rs.getInt("current_version_no"), rs.getBoolean("shared_with_client"),
                    rs.getObject("retention_policy_id", UUID.class), until == null ? null : until.toLocalDate(),
                    rs.getObject("created_by", UUID.class), rs.getTimestamp("created_at").toInstant(),
                    rs.getTimestamp("updated_at").toInstant());
        }, id);
    }

    private Doc readable(UUID id) {
        Integer exists = jdbc.queryForObject("select count(*) from documents where id = ?", Integer.class, id);
        Doc d = exists != null && exists > 0 ? load(id) : null;
        if (d == null || !canView(d)) throw ApiException.notFound("Document");
        return d;
    }

    private Doc writable(UUID id) {
        Doc d = readable(id);
        boolean ok = CurrentUser.has("DOCUMENT_WRITE") && (d.matterId() == null || matterAccess.canWrite(d.matterId()));
        if (!ok) throw forbidden("You may not change this document");
        return d;
    }

    private boolean canView(Doc d) {
        if (!CurrentUser.has("DOCUMENT_READ")) return false;
        if (d.matterId() != null ? !matterAccess.canRead(d.matterId()) : !CurrentUser.has("CLIENT_READ")) return false;
        if (d.confidentiality() != Confidentiality.HIGHLY_CONFIDENTIAL) return true;
        return hasDirectConfidentialAccess(d) || CurrentUser.has("CONFIDENTIAL_ACCESS");
    }

    /** The uploader, the matter's lead lawyer, or someone given an explicit grant. */
    private boolean hasDirectConfidentialAccess(Doc d) {
        UUID me = CurrentUser.require().id();
        if (d.createdBy().equals(me) || (d.matterId() != null && matterAccess.isLead(d.matterId()))) return true;
        Integer granted = jdbc.queryForObject("select count(*) from document_permissions where document_id = ? and user_id = ?",
                Integer.class, d.id(), me);
        return granted != null && granted > 0;
    }

    private boolean canManagePermissions(Doc d) {
        return d.createdBy().equals(CurrentUser.require().id()) || (d.matterId() != null && matterAccess.isLead(d.matterId()));
    }

    private DocumentDetail detail(Doc d, boolean includeGrants) {
        String matterRef = d.matterId() == null ? null
                : jdbc.queryForObject("select reference from matters where id = ?", String.class, d.matterId());
        CategoryDto cat = d.categoryId() == null ? null : jdbc.query(
                "select id, code, name from document_categories where id = ?",
                rs -> rs.next() ? new CategoryDto(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3)) : null,
                d.categoryId());
        PolicyDto policy = d.policyId() == null ? null : jdbc.query(
                "select id, code, name, retention_years, description from retention_policies where id = ?",
                rs -> rs.next() ? new PolicyDto(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
                        rs.getInt(4), rs.getString(5)) : null, d.policyId());
        String creator = jdbc.queryForObject("select full_name from users where id = ?", String.class, d.createdBy());
        List<VersionDto> versions = jdbc.query("""
                select v.version_no, v.original_filename, v.content_type, v.size_bytes, v.sha256, v.comment,
                       u.full_name, v.uploaded_at
                from document_versions v join users u on u.id = v.uploaded_by
                where v.document_id = ? order by v.version_no desc
                """, (rs, i) -> new VersionDto(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getLong(4),
                rs.getString(5), rs.getString(6), rs.getString(7), rs.getTimestamp(8).toInstant()), d.id());
        List<UUID> grants = includeGrants ? jdbc.queryForList(
                "select user_id from document_permissions where document_id = ?", UUID.class, d.id()) : List.of();
        boolean write = CurrentUser.has("DOCUMENT_WRITE") && (d.matterId() == null || matterAccess.canWrite(d.matterId()));
        return new DocumentDetail(d.id(), d.title(), d.description(), d.matterId(), matterRef, d.clientId(), cat,
                d.confidentiality(), d.status(), d.currentVersionNo(), d.shared(), policy, d.retentionUntil(), creator,
                d.createdAt(), d.updatedAt(), versions, grants,
                new DocumentAccess(write, canManagePermissions(d), write && CurrentUser.has("DOCUMENT_SHARE")));
    }

    private void storeVersion(UUID docId, int versionNo, FileValidator.Validated v, String comment, UUID by) {
        String key = UUID.randomUUID().toString();
        try {
            storage.store(key, v.bytes());
        } catch (IOException e) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "STORAGE_ERROR", "The file could not be stored");
        }
        jdbc.update("""
                insert into document_versions (document_id, version_no, storage_key, original_filename, content_type,
                                               size_bytes, sha256, comment, uploaded_by)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, docId, versionNo, key, v.filename(), v.contentType(), v.bytes().length, sha256(v.bytes()),
                comment, by);
    }

    private void requireCategory(UUID id) {
        Integer n = jdbc.queryForObject("select count(*) from document_categories where id = ?", Integer.class, id);
        if (n == null || n == 0) throw ApiException.badRequest("INVALID_CATEGORY", "Unknown document category");
    }

    private void log(UUID docId, Integer version, String action) {
        String ip = RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes a
                ? ((HttpServletRequest) a.getRequest()).getRemoteAddr() : null;
        jdbc.update("insert into document_access_log (document_id, version_no, user_id, action, ip_address) values (?, ?, ?, ?, ?)",
                docId, version, CurrentUser.require().id(), action, ip);
    }

    private static ApiException forbidden(String message) {
        return new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", message);
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String blank(String s) { return s == null || s.isBlank() ? null : s.trim(); }
}
