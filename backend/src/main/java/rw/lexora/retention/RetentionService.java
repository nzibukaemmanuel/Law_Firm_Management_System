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

    public record Result(Item item, ApprovalService.Request approval) {}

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
        String where = switch (scope == null ? "due" : scope) {
            case "soon" -> "d.retention_until >= ? and d.retention_until <= ? and not d.legal_hold";
            case "hold" -> "d.legal_hold and ?::date is not null and ?::date is not null";
            default -> "d.retention_until < ? and not d.legal_hold and ?::date is not null";
        };
        return jdbc.query(BASE + " where " + where + " order by d.retention_until nulls last, d.title limit 500",
                (rs, i) -> item(rs, t), "soon".equals(scope) ? new Object[] {Date.valueOf(t), Date.valueOf(t.plusDays(SOON_DAYS))}
                        : new Object[] {Date.valueOf(t), Date.valueOf(t)});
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
}
