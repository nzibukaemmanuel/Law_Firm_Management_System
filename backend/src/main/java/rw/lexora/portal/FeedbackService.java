package rw.lexora.portal;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.audit.AuditService;
import rw.lexora.common.api.ApiException;
import rw.lexora.identity.security.CurrentUser;
import rw.lexora.matters.MatterAccessService;

/**
 * A short survey once a matter has closed: a rating from 1 to 5 and an optional comment, answered once or skipped.
 * Staff see the answers for matters they may read; the client only ever sees their own invitations.
 */
@Service
@Transactional
public class FeedbackService {
    public record Pending(UUID matterId, String reference, String title) {}

    public record Answer(@Min(1) @Max(5) int rating, @Size(max = 1000) String comment) {}

    public record Entry(UUID matterId, String reference, String clientName, Integer rating, String comment, boolean skipped, Instant at) {}

    public record Summary(int answered, Double average, int skipped, List<Entry> recent) {}

    private final JdbcTemplate jdbc;
    private final MatterAccessService matters;
    private final AuditService audit;

    public FeedbackService(JdbcTemplate jdbc, MatterAccessService matters, AuditService audit) {
        this.jdbc = jdbc;
        this.matters = matters;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<Pending> pending(UUID clientId) {
        return jdbc.query("""
                select m.id, m.reference, m.title from matters m
                where m.client_id = ? and m.status in ('CLOSED','ARCHIVED') and not exists (select 1 from matter_feedback f where f.matter_id = m.id)
                order by m.closed_on desc nulls last, m.opened_on desc limit 20
                """, (rs, i) -> new Pending(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3)), clientId);
    }

    public void answer(UUID clientId, UUID matterId, Answer a) {
        requireClosed(clientId, matterId);
        insert(clientId, matterId, a.rating(), a.comment() == null || a.comment().isBlank() ? null : a.comment().trim(), false);
        audit.record("MATTER_FEEDBACK_GIVEN", "MATTER", matterId.toString(), Map.of("rating", a.rating()));
    }

    public void skip(UUID clientId, UUID matterId) {
        requireClosed(clientId, matterId);
        insert(clientId, matterId, null, null, true);
    }

    private void requireClosed(UUID clientId, UUID matterId) {
        if (!Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists (select 1 from matters where id = ? and client_id = ? and status in ('CLOSED','ARCHIVED'))", Boolean.class, matterId, clientId))) {
            throw ApiException.notFound("Matter");
        }
    }

    private void insert(UUID clientId, UUID matterId, Integer rating, String comment, boolean skipped) {
        try {
            jdbc.update("insert into matter_feedback (matter_id, client_id, rating, comment, skipped, created_by) values (?, ?, ?, ?, ?, ?)",
                    matterId, clientId, rating, comment, skipped, CurrentUser.require().id());
        } catch (DuplicateKeyException e) {
            throw new ApiException(HttpStatus.CONFLICT, "ALREADY_ANSWERED", "This survey has already been answered");
        }
    }

    @Transactional(readOnly = true)
    public Summary summary() {
        record Raw(UUID matterId, String ref, String client, Integer rating, String comment, boolean skipped, Instant at) {}
        List<Raw> all = jdbc.query("""
                select f.matter_id, m.reference, coalesce(c.company_name, trim(coalesce(c.first_name,'') || ' ' || coalesce(c.last_name,''))),
                       f.rating, f.comment, f.skipped, f.created_at
                from matter_feedback f join matters m on m.id = f.matter_id join clients c on c.id = f.client_id
                order by f.created_at desc limit 500
                """, (rs, i) -> new Raw(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
                rs.getObject(4) == null ? null : rs.getInt(4), rs.getString(5), rs.getBoolean(6), rs.getTimestamp(7).toInstant()));
        List<Raw> visible = all.stream().filter(r -> matters.canRead(r.matterId())).toList();
        List<Raw> answered = visible.stream().filter(r -> !r.skipped()).toList();
        Double avg = answered.isEmpty() ? null : Math.round(answered.stream().mapToInt(Raw::rating).average().orElse(0) * 10) / 10.0;
        List<Entry> recent = answered.stream().limit(50).map(r -> new Entry(r.matterId(), r.ref(), r.client(), r.rating(), r.comment(), false, r.at())).toList();
        return new Summary(answered.size(), avg, visible.size() - answered.size(), recent);
    }
}
