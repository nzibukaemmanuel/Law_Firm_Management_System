package rw.lexora.privacy;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.sql.Date;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.audit.AuditService;
import rw.lexora.common.api.ApiException;
import rw.lexora.identity.security.CurrentUser;
import rw.lexora.matters.MatterService;

/**
 * Consent history and data-subject requests. Consent is an append-only ledger: the current position for a purpose
 * is its latest entry, and withdrawing consent is a new entry rather than an edit. Requests carry a response
 * deadline; the statutory period must be confirmed by counsel, so it is a configurable constant, not legal advice.
 */
@Service
@Transactional
public class PrivacyService {
    /** Response window for data-subject requests. Confirm with counsel before go-live. */
    static final int RESPONSE_DAYS = 30;
    static final Set<String> PURPOSES = Set.of("SERVICE_DELIVERY", "MARKETING", "THIRD_PARTY_SHARING",
            "CROSS_BORDER_TRANSFER", "PORTAL_COMMUNICATION");
    static final Set<String> METHODS = Set.of("WRITTEN", "VERBAL", "ELECTRONIC", "ENGAGEMENT_LETTER");
    static final Set<String> TYPES = Set.of("ACCESS", "CORRECTION", "ERASURE", "OBJECTION", "PORTABILITY");

    public record ConsentRequest(@NotBlank String purpose, @NotNull Boolean granted, @NotBlank String method,
                                 @Size(max = 500) String notes) {}

    public record Consent(UUID id, String purpose, boolean granted, String method, String notes, String recordedBy,
                          Instant recordedAt) {}

    public record ConsentPosition(String purpose, Boolean granted, Instant since) {}

    public record ConsentView(List<ConsentPosition> current, List<Consent> history) {}

    public record DataRequestCreate(@NotBlank String requestType, @NotBlank @Size(max = 2000) String details) {}

    public record Decision(@NotNull Boolean fulfilled, @NotBlank @Size(max = 1000) String notes) {}

    public record DataRequest(UUID id, UUID clientId, String clientName, String requestType, String details, String status,
                              LocalDate dueDate, boolean overdue, String decisionNotes, Instant createdAt) {}

    private final JdbcTemplate jdbc;
    private final AuditService audit;

    public PrivacyService(JdbcTemplate jdbc, AuditService audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    private void requireClient(UUID id) {
        if (Boolean.FALSE.equals(jdbc.queryForObject("select exists (select 1 from clients where id = ?)", Boolean.class, id))) {
            throw ApiException.notFound("Client");
        }
    }

    @Transactional(readOnly = true)
    public ConsentView consent(UUID clientId) {
        requireClient(clientId);
        List<Consent> history = jdbc.query("""
                select c.id, c.purpose, c.granted, c.method, c.notes, u.full_name, c.recorded_at from consent_records c
                join users u on u.id = c.recorded_by where c.client_id = ? order by c.recorded_at desc
                """, (rs, i) -> new Consent(rs.getObject(1, UUID.class), rs.getString(2), rs.getBoolean(3), rs.getString(4),
                rs.getString(5), rs.getString(6), rs.getTimestamp(7).toInstant()), clientId);
        List<ConsentPosition> current = PURPOSES.stream().sorted().map(p -> history.stream()
                .filter(h -> h.purpose().equals(p)).findFirst()
                .map(h -> new ConsentPosition(p, h.granted(), h.recordedAt())).orElse(new ConsentPosition(p, null, null))).toList();
        return new ConsentView(current, history);
    }

    public ConsentView recordConsent(UUID clientId, ConsentRequest req) {
        requireClient(clientId);
        String purpose = req.purpose().toUpperCase();
        String method = req.method().toUpperCase();
        if (!PURPOSES.contains(purpose) || !METHODS.contains(method)) {
            throw ApiException.badRequest("INVALID_CONSENT", "Unknown purpose or method");
        }
        jdbc.update("insert into consent_records (client_id, purpose, granted, method, notes, recorded_by) values (?, ?, ?, ?, ?, ?)",
                clientId, purpose, req.granted(), method, req.notes(), CurrentUser.require().id());
        audit.record(req.granted() ? "CONSENT_GRANTED" : "CONSENT_WITHDRAWN", "CLIENT", clientId.toString(), Map.of("purpose", purpose));
        return consent(clientId);
    }

    public DataRequest openRequest(UUID clientId, DataRequestCreate req) {
        requireClient(clientId);
        String type = req.requestType().toUpperCase();
        if (!TYPES.contains(type)) throw ApiException.badRequest("INVALID_REQUEST_TYPE", "Unknown request type");
        UUID id = jdbc.queryForObject("""
                insert into data_requests (client_id, request_type, details, due_date, created_by) values (?, ?, ?, ?, ?) returning id
                """, UUID.class, clientId, type, req.details().trim(),
                Date.valueOf(LocalDate.now(MatterService.FIRM_ZONE).plusDays(RESPONSE_DAYS)), CurrentUser.require().id());
        audit.record("DATA_REQUEST_OPENED", "CLIENT", clientId.toString(), Map.of("type", type));
        return get(id);
    }

    @Transactional(readOnly = true)
    public List<DataRequest> requests(String status) {
        return jdbc.query("select id from data_requests where (?::text is null or status = ?) order by due_date, created_at",
                (rs, i) -> get(rs.getObject(1, UUID.class)), status, status);
    }

    @Transactional(readOnly = true)
    public List<DataRequest> requestsFor(UUID clientId) {
        requireClient(clientId);
        return jdbc.query("select id from data_requests where client_id = ? order by created_at desc",
                (rs, i) -> get(rs.getObject(1, UUID.class)), clientId);
    }

    public DataRequest decide(UUID id, Decision d) {
        DataRequest r = get(id);
        if (!"OPEN".equals(r.status())) throw new ApiException(HttpStatus.CONFLICT, "INVALID_TRANSITION", "Already decided");
        jdbc.update("update data_requests set status = ?, decision_notes = ?, decided_by = ?, decided_at = now() where id = ?",
                d.fulfilled() ? "FULFILLED" : "REJECTED", d.notes().trim(), CurrentUser.require().id(), id);
        audit.record("DATA_REQUEST_DECIDED", "CLIENT", r.clientId().toString(), Map.of("fulfilled", d.fulfilled()));
        return get(id);
    }

    private DataRequest get(UUID id) {
        LocalDate today = LocalDate.now(MatterService.FIRM_ZONE);
        return jdbc.query("""
                select d.*, coalesce(c.company_name, trim(coalesce(c.first_name,'') || ' ' || coalesce(c.last_name,''))) as cname
                from data_requests d join clients c on c.id = d.client_id where d.id = ?
                """, (rs, i) -> {
            LocalDate due = rs.getDate("due_date").toLocalDate();
            String st = rs.getString("status");
            return new DataRequest(id, rs.getObject("client_id", UUID.class), rs.getString("cname"), rs.getString("request_type"),
                    rs.getString("details"), st, due, "OPEN".equals(st) && due.isBefore(today), rs.getString("decision_notes"),
                    rs.getTimestamp("created_at").toInstant());
        }, id).stream().findFirst().orElseThrow(() -> ApiException.notFound("Request"));
    }
}
