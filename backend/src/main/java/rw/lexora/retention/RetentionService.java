package rw.lexora.retention;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.sql.Date;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import rw.lexora.approvals.ApprovalService;
import rw.lexora.audit.AuditService;
import rw.lexora.common.api.ApiException;
import rw.lexora.documents.DocumentStorage;
import rw.lexora.identity.security.CurrentUser;
import rw.lexora.matters.MatterService;

/**
 * Retention review. Documents carry a retention date; nothing is ever deleted automatically. After the date an authorised
 * person can extend it, place a legal hold, or request disposal, which needs a second person's approval. A legal hold
 * blocks disposal until released. Disposal removes the file and its metadata and keeps a proof record without content.
 */
@Service
@Transactional
public class RetentionService {
    private static final Logger log = LoggerFactory.getLogger(RetentionService.class);
    static final int SOON_DAYS = 90;

    public record Item(UUID id, String title, String matterReference, String clientName, String category, String policy,
                       LocalDate retentionUntil, long daysOverdue, boolean legalHold, String legalHoldReason,
                       String confidentiality, int versions, long totalBytes, boolean disposalPending) {}

    public record Summary(long pastRetention, long comingUp, long onHold, long disposed) {}

    public record Disposal(UUID id, String title, String matterReference, String clientName, String category, int versions,
                           LocalDate retentionUntil, String reason, String requestedBy, String approvedBy, Instant disposedAt) {}

    public record Result(Item item, ApprovalService.Request approval, Disposal disposal) {}

    public record ExtendRequest(@NotNull LocalDate newDate, @NotBlank @Size(max = 500) String reason) {}

    public record ReasonRequest(@NotBlank @Size(max = 500) String reason) {}

    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final ApprovalService approvals;
    private final DocumentStorage storage;

    public RetentionService(JdbcTemplate jdbc, AuditService audit, ApprovalService approvals, DocumentStorage storage) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.approvals = approvals;
        this.storage = storage;
    }

    private static LocalDate today() {
        return LocalDate.now(MatterService.FIRM_ZONE);
    }

    // ---- reads ------------------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public Summary summary() {
        LocalDate t = today();
        return jdbc.queryForObject("""
                select count(*) filter (where retention_until < ? and not legal_hold),
                       count(*) filter (where retention_until >= ? and retention_until <= ? and not legal_hold),
                       count(*) filter (where legal_hold),
                       (select count(*) from document_disposals)
                from documents where retention_until is not null or legal_hold
                """, (rs, i) -> new Summary(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getLong(4)),
                Date.valueOf(t), Date.valueOf(t), Date.valueOf(t.plusDays(SOON_DAYS)));
    }

    /** @param scope due (past retention), soon (next 90 days) or hold (under legal hold) */
    @Transactional(readOnly = true)
    public List<Item> items(String scope) {
        LocalDate t = today();
        String where;
        Object[] args;
        switch (scope == null ? "due" : scope) {
            case "soon" -> {
                where = "d.retention_until >= ? and d.retention_until <= ? and not d.legal_hold";
                args = new Object[] {Date.valueOf(t), Date.valueOf(t.plusDays(SOON_DAYS))};
            }
            case "hold" -> {
                where = "d.legal_hold";
                args = new Object[0];
            }
            default -> {
                where = "d.retention_until < ? and not d.legal_hold";
                args = new Object[] {Date.valueOf(t)};
            }
        }
        return jdbc.query(BASE + " where " + where + " order by d.retention_until nulls last, d.title limit 500", (rs, i) -> item(rs, t), args);
    }

    private static final String BASE = """
            select d.id, d.title, m.reference,
                   coalesce(c.company_name, trim(coalesce(c.first_name,'') || ' ' || coalesce(c.last_name,''))),
                   cat.name, p.name, d.retention_until, d.legal_hold, d.legal_hold_reason, d.confidentiality,
                   (select count(*) from document_versions v where v.document_id = d.id),
                   (select coalesce(sum(v.size_bytes), 0) from document_versions v where v.document_id = d.id),
                   exists (select 1 from approval_requests a where a.entity_id = d.id and a.action = 'DOCUMENT_DISPOSAL' and a.status = 'PENDING')
            from documents d left join matters m on m.id = d.matter_id
            left join clients c on c.id = coalesce(d.client_id, m.client_id)
            left join document_categories cat on cat.id = d.category_id left join retention_policies p on p.id = d.retention_policy_id
            """;

    private static Item item(java.sql.ResultSet rs, LocalDate today) throws java.sql.SQLException {
        LocalDate until = rs.getDate(7) == null ? null : rs.getDate(7).toLocalDate();
        return new Item(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6),
                until, until == null ? 0 : Math.max(0, java.time.temporal.ChronoUnit.DAYS.between(until, today)), rs.getBoolean(8),
                rs.getString(9), rs.getString(10), rs.getInt(11), rs.getLong(12), rs.getBoolean(13));
    }

    private Item get(UUID id) {
        return jdbc.query(BASE + " where d.id = ?", (rs, i) -> item(rs, today()), id).stream().findFirst()
                .orElseThrow(() -> ApiException.notFound("Document"));
    }

    // ---- extend and legal hold --------------------------------------------------------------------------------

    public Item extend(UUID id, ExtendRequest req) {
        Item d = get(id);
        if (d.retentionUntil() == null) throw ApiException.badRequest("NO_RETENTION", "This document has no retention date to extend");
        if (!req.newDate().isAfter(d.retentionUntil()) || !req.newDate().isAfter(today())) {
            throw ApiException.badRequest("DATE_NOT_LATER", "The new date must be in the future and later than the current retention date");
        }
        jdbc.update("update documents set retention_until = ?, updated_at = now() where id = ?", Date.valueOf(req.newDate()), id);
        audit.record("RETENTION_EXTENDED", "DOCUMENT", id.toString(),
                Map.of("from", d.retentionUntil().toString(), "to", req.newDate().toString(), "reason", req.reason().trim()));
        return get(id);
    }

    public Item placeHold(UUID id, ReasonRequest req) {
        if (get(id).legalHold()) throw new ApiException(HttpStatus.CONFLICT, "ALREADY_ON_HOLD", "This document is already on legal hold");
        jdbc.update("update documents set legal_hold = true, legal_hold_reason = ?, legal_hold_by = ?, legal_hold_at = now() where id = ?",
                req.reason().trim(), CurrentUser.require().id(), id);
        audit.record("LEGAL_HOLD_PLACED", "DOCUMENT", id.toString(), Map.of("reason", req.reason().trim()));
        return get(id);
    }

    public Item releaseHold(UUID id, ReasonRequest req) {
        if (!get(id).legalHold()) throw new ApiException(HttpStatus.CONFLICT, "NOT_ON_HOLD", "This document is not on legal hold");
        jdbc.update("update documents set legal_hold = false, legal_hold_reason = null, legal_hold_by = null, legal_hold_at = null where id = ?", id);
        audit.record("LEGAL_HOLD_RELEASED", "DOCUMENT", id.toString(), Map.of("reason", req.reason().trim()));
        return get(id);
    }

    // ---- disposal (needs a second person) ---------------------------------------------------------------------

    /** Asks for the document to be disposed of permanently. It happens only when someone else approves. */
    public Result requestDisposal(UUID id, ReasonRequest req) {
        Item d = get(id);
        checkDisposable(d);
        if (d.disposalPending()) throw new ApiException(HttpStatus.CONFLICT, "ALREADY_PENDING", "A disposal request for this document is already waiting");
        if (!approvals.required()) return new Result(null, null, dispose(id, req.reason().trim(), CurrentUser.require().id(), null));
        return new Result(get(id), approvals.submit("DOCUMENT_DISPOSAL", "DOCUMENT", id, d.title(),
                "Permanently dispose of \"" + d.title() + "\" (retention ended " + d.retentionUntil() + "): " + req.reason().trim(),
                Map.of("reason", req.reason().trim())), null);
    }

    private void checkDisposable(Item d) {
        if (d.legalHold()) throw new ApiException(HttpStatus.CONFLICT, "LEGAL_HOLD", "This document is on legal hold; release the hold first");
        if (d.retentionUntil() == null || !d.retentionUntil().isBefore(today())) {
            throw new ApiException(HttpStatus.CONFLICT, "RETENTION_NOT_ENDED", "The retention period has not ended");
        }
    }

    /**
     * Removes the document, its versions and files, and keeps a proof record without any content. The files are deleted
     * only after the database change commits, so a failure never leaves a document pointing at missing files.
     */
    Disposal dispose(UUID id, String reason, UUID requestedBy, UUID approvedBy) {
        Item d = get(id);
        checkDisposable(d);
        var versions = jdbc.query("select storage_key, sha256, size_bytes from document_versions where document_id = ? order by version_no",
                (rs, i) -> new Object[] {rs.getString(1), rs.getString(2), rs.getLong(3)}, id);
        String hashes = String.join("\n", versions.stream().map(v -> (String) v[1]).toList());
        long bytes = versions.stream().mapToLong(v -> (long) v[2]).sum();
        UUID disposalId = jdbc.queryForObject("""
                insert into document_disposals (document_id, title, matter_ref, client_name, category, version_count, total_bytes,
                                                file_hashes, retention_until, reason, requested_by, approved_by)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) returning id
                """, UUID.class, id, d.title(), d.matterReference(), d.clientName(), d.category(), versions.size(), bytes, hashes,
                Date.valueOf(d.retentionUntil()), reason, requestedBy, approvedBy);
        jdbc.update("update portal_uploads set document_id = null where document_id = ?", id);
        jdbc.update("delete from documents where id = ?", id); // versions, grants and the access log go with it
        List<String> keys = versions.stream().map(v -> (String) v[0]).toList();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                for (String key : keys) {
                    try {
                        storage.delete(key);
                    } catch (IOException e) {
                        log.error("Disposed document {} but could not delete stored file {}; remove it by hand", id, key, e);
                    }
                }
            }
        });
        audit.record("DOCUMENT_DISPOSED", "DOCUMENT", id.toString(), Map.of("versions", versions.size(), "disposalId", disposalId.toString()));
        return disposals().stream().filter(x -> x.id().equals(disposalId)).findFirst().orElseThrow();
    }

    @Transactional(readOnly = true)
    public List<Disposal> disposals() {
        return jdbc.query("""
                select x.id, x.title, x.matter_ref, x.client_name, x.category, x.version_count, x.retention_until, x.reason,
                       r.full_name, a.full_name, x.disposed_at
                from document_disposals x join users r on r.id = x.requested_by left join users a on a.id = x.approved_by
                order by x.disposed_at desc limit 300
                """, (rs, i) -> new Disposal(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
                rs.getInt(6), rs.getDate(7).toLocalDate(), rs.getString(8), rs.getString(9), rs.getString(10), rs.getTimestamp(11).toInstant()));
    }
}
