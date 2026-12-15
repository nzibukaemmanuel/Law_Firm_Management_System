package rw.lexora.clients;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.approvals.ApprovalService;
import rw.lexora.audit.AuditService;
import rw.lexora.common.api.ApiException;
import rw.lexora.identity.security.CurrentUser;

/**
 * Permanent deletion of a client. It is for an archived client that nothing refers to (a record made by mistake, a
 * duplicate, a test): the firm keeps every client that has matters, invoices, trust money, documents, messages or
 * consent records, so those can only stay archived. Deleting needs a reason and, unless approvals are switched off,
 * a second person's approval. The audit trail keeps the fact that it happened, with the reference but not the name.
 */
@Service
@Transactional
public class ClientDeletionService {
    public record DeleteRequest(@NotBlank @Size(max = 500) String reason) {}

    /** {@code deleted} is true when it was done now; otherwise {@code approval} is the request now waiting. */
    public record Outcome(boolean deleted, ApprovalService.Request approval) {}

    /** What refers to a client: a label for the message, and a count query that takes the client id (once). */
    private record Records(String label, String countSql) {}

    private static final List<Records> RECORDS = List.of(
            new Records("matter", "select count(*) from matters where client_id = ?"),
            new Records("invoice", "select count(*) from invoices where client_id = ?"),
            new Records("trust account", "select count(*) from trust_accounts where client_id = ?"),
            new Records("trust entry", "select count(*) from trust_entries where client_id = ?"),
            new Records("document", "select count(*) from documents where client_id = ?"),
            new Records("calendar event", "select count(*) from calendar_events where client_id = ?"),
            new Records("conflict check", "select count(*) from conflict_checks where client_id = ?"),
            new Records("consent record", "select count(*) from consent_records where client_id = ?"),
            new Records("data request", "select count(*) from data_requests where client_id = ?"),
            new Records("portal upload", "select count(*) from portal_uploads where client_id = ?"),
            new Records("appointment request", "select count(*) from appointment_requests where client_id = ?"),
            new Records("message", "select count(*) from messages where client_id = ?"),
            new Records("communication log entry", "select count(*) from communication_log where client_id = ?"),
            new Records("portal login", "select count(*) from client_users where client_id = ?"));

    private final JdbcTemplate jdbc;
    private final ApprovalService approvals;
    private final AuditService audit;

    public ClientDeletionService(JdbcTemplate jdbc, ApprovalService approvals, AuditService audit) {
        this.jdbc = jdbc;
        this.approvals = approvals;
        this.audit = audit;
    }

    private record Basics(String reference, String name, String status) {}

    private Basics basics(UUID id) {
        List<Basics> rows = jdbc.query("select reference, display_name, status from clients where id = ?",
                (rs, i) -> new Basics(rs.getString(1), rs.getString(2), rs.getString(3)), id);
        if (rows.isEmpty()) throw ApiException.notFound("Client");
        return rows.get(0);
    }

    /** Throws 409 saying what is in the way. Checked when asking and again when carrying it out. */
    private Basics requireDeletable(UUID id) {
        Basics c = basics(id);
        if (!"ARCHIVED".equals(c.status())) {
            throw new ApiException(HttpStatus.CONFLICT, "NOT_ARCHIVED", "Archive the client first. Only an archived client can be deleted.");
        }
        List<String> found = new ArrayList<>();
        for (Records r : RECORDS) {
            Long n = jdbc.queryForObject(r.countSql(), Long.class, id);
            if (n != null && n > 0) found.add(n + " " + r.label() + (n == 1 ? "" : "s"));
        }
        if (!found.isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT, "CLIENT_HAS_RECORDS",
                    "This client cannot be deleted because it still has " + String.join(", ", found)
                            + ". Remove or delete them first (messages can be deleted from the client's chat), or leave the client archived.");
        }
        return c;
    }

    public Outcome request(UUID id, String reason) {
        Basics c = requireDeletable(id);
        String why = reason.trim();
        if (!approvals.required()) {
            delete(id, why, CurrentUser.require().id(), null);
            return new Outcome(true, null);
        }
        return new Outcome(false, approvals.submit("CLIENT_DELETE", "CLIENT", id, c.name() + " (" + c.reference() + ")",
                "Permanently delete the archived client " + c.name() + " (" + c.reference() + "): " + why, Map.of("reason", why)));
    }

    /** Does the deletion. Called directly when approvals are off, and by the executor once someone else approves. */
    void delete(UUID id, String reason, UUID requestedBy, UUID approvedBy) {
        Basics c = requireDeletable(id);
        try {
            jdbc.update("delete from clients where id = ?", id); // contacts and document folders go with it
        } catch (DataIntegrityViolationException e) {
            throw new ApiException(HttpStatus.CONFLICT, "CLIENT_HAS_RECORDS",
                    "This client is still referred to by other records and cannot be deleted. Leave it archived.");
        }
        Map<String, Object> details = new HashMap<>();
        details.put("reference", c.reference());
        details.put("reason", reason);
        details.put("requestedBy", requestedBy.toString());
        if (approvedBy != null) details.put("approvedBy", approvedBy.toString());
        audit.record("CLIENT_DELETED", "CLIENT", id.toString(), details);
    }
}
