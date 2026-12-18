package rw.lexora.conflicts;

import java.sql.Timestamp;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.audit.AuditService;
import rw.lexora.common.api.ApiException;
import rw.lexora.common.persistence.ReferenceGenerator;
import rw.lexora.conflicts.ConflictDtos.*;
import rw.lexora.identity.security.CurrentUser;

/**
 * The system only FLAGS possible matches (exact identifier, or a similar name using pg_trgm). A person holding
 * CONFLICT_REVIEW records the decision; the software never decides that a conflict does or does not exist.
 */
@Service
@Transactional
public class ConflictService {
    private static final double NAME_THRESHOLD = 0.5;
    private static final String SELECT_ID_FROM_CHECKS = "select id from conflict_checks where id = ?";
    private final JdbcTemplate jdbc;
    private final ReferenceGenerator references;
    private final AuditService audit;
    private final rw.lexora.notification.NotificationService notifications;

    public ConflictService(JdbcTemplate jdbc, ReferenceGenerator references, AuditService audit,
                           rw.lexora.notification.NotificationService notifications) {
        this.jdbc = jdbc;
        this.references = references;
        this.audit = audit;
        this.notifications = notifications;
    }

    public CheckDetail run(CheckRequest req) {
        UUID id = UUID.randomUUID();
        UUID me = CurrentUser.require().id();
        String ref = references.conflict();
        jdbc.update("""
                insert into conflict_checks (id, reference, requested_by, client_id, purpose, status)
                values (?, ?, ?, ?, ?, 'PENDING_REVIEW')
                """, id, ref, me, req.clientId(), blank(req.purpose()));
        int matches = 0;
        for (SubjectRequest s : req.subjects()) {
            UUID subjectId = UUID.randomUUID();
            jdbc.update("insert into conflict_subjects (id, check_id, name, role, identifier) values (?, ?, ?, ?, ?)",
                    subjectId, id, s.name().trim(), s.role().name(), blank(s.identifier()));
            matches += match(id, subjectId, s.name().trim(), blank(s.identifier()));
        }
        if (matches == 0) jdbc.update("update conflict_checks set status = 'NO_MATCHES' where id = ?", id);
        // Subject names are personal data: record only counts in the audit trail.
        audit.record("CONFLICT_CHECK_RUN", "CONFLICT_CHECK", id.toString(),
                Map.of("reference", ref, "subjects", req.subjects().size(), "matches", matches));
        return detail(id);
    }

    @Transactional(readOnly = true)
    public List<CheckSummary> list() {
        boolean all = CurrentUser.has("CONFLICT_REVIEW");
        return jdbc.query("""
                select c.id, c.reference, c.purpose, c.status, c.decision, u.full_name, c.created_at,
                       (select count(*) from conflict_matches m where m.check_id = c.id) as matches
                from conflict_checks c join users u on u.id = c.requested_by
                where (? or c.requested_by = ?) order by c.created_at desc limit 200
                """, (rs, i) -> new CheckSummary(rs.getObject("id", UUID.class), rs.getString("reference"),
                rs.getString("purpose"), rs.getString("status"), rs.getString("decision"), rs.getString("full_name"),
                rs.getInt("matches"), rs.getTimestamp("created_at").toInstant()), all, CurrentUser.require().id());
    }

    @Transactional(readOnly = true)
    public CheckDetail get(UUID id) {
        return detail(id);
    }

    public CheckDetail review(UUID id, ReviewRequest req) {
        visible(id);
        String status = jdbc.queryForObject("select status from conflict_checks where id = ?", String.class, id);
        if ("REVIEWED".equals(status)) throw ApiException.conflict("This check has already been reviewed");
        if (req.decision() != Decision.NO_CONFLICT && (req.notes() == null || req.notes().isBlank())) {
            throw ApiException.badRequest("NOTES_REQUIRED", "Explain the decision when a conflict is flagged");
        }
        jdbc.update("""
                update conflict_checks set status = 'REVIEWED', decision = ?, reviewed_by = ?, reviewed_at = now(),
                       review_notes = ? where id = ?
                """, req.decision().name(), CurrentUser.require().id(), blank(req.notes()), id);
        audit.record("CONFLICT_CHECK_REVIEWED", "CONFLICT_CHECK", id.toString(), Map.of("decision", req.decision().name()));
        return detail(id);
    }

    /** True when the check allows a matter to be opened: no matches found, or a reviewer cleared it. */
    @Transactional(readOnly = true)
    public boolean isCleared(UUID checkId) {
        Boolean ok = jdbc.queryForObject("""
                select exists (select 1 from conflict_checks where id = ?
                  and (status = 'NO_MATCHES' or (status = 'REVIEWED' and decision = 'NO_CONFLICT')))
                """, Boolean.class, checkId);
        return Boolean.TRUE.equals(ok);
    }

    /**
     * A look-up for a single name that records nothing: used while a client or party is being typed in, so a possible
     * conflict is seen before the full check. It never decides anything; the full check and its reviewer still do.
     */
    @Transactional(readOnly = true)
    public List<QuickMatch> quick(String name) {
        String n = name == null ? "" : name.trim();
        if (n.length() < 3) return List.of();
        return jdbc.query("""
                select entity_type, matched_name, client_reference, matter_reference, score from (
                    select 'CLIENT' as entity_type, c.display_name as matched_name, c.reference as client_reference, null::text as matter_reference,
                           similarity(lower(c.display_name), lower(?)) as score from clients c
                    union all
                    select 'CLIENT_CONTACT', k.full_name, c.reference, null, similarity(lower(k.full_name), lower(?))
                    from client_contacts k join clients c on c.id = k.client_id
                    union all
                    select 'MATTER_PARTY', p.name, c.reference, m.reference, similarity(lower(p.name), lower(?))
                    from matter_parties p join matters m on m.id = p.matter_id join clients c on c.id = m.client_id) x
                where score >= ? order by score desc, matched_name limit 5
                """, (rs, i) -> new QuickMatch(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getDouble(5)),
                n, n, n, NAME_THRESHOLD);
    }

    /**
     * A party added to a matter after it was opened was not part of its conflict check. If the name resembles one of the
     * firm's other clients (or their contacts), everyone who can review conflicts and the matter's lead lawyer are told.
     * The notification carries no names; the link leads to a new check. Returns true when someone was told.
     */
    public boolean watchParty(UUID matterId, String name) {
        String n = name == null ? "" : name.trim();
        if (n.length() < 3) return false;
        Boolean similar = jdbc.queryForObject("""
                select exists (select 1 from clients c where c.id <> (select client_id from matters where id = ?)
                                 and similarity(lower(c.display_name), lower(?)) >= ?)
                    or exists (select 1 from client_contacts k where k.client_id <> (select client_id from matters where id = ?)
                                 and similarity(lower(k.full_name), lower(?)) >= ?)
                """, Boolean.class, matterId, n, NAME_THRESHOLD, matterId, n, NAME_THRESHOLD);
        if (!Boolean.TRUE.equals(similar)) return false;
        String ref = jdbc.queryForObject("select reference from matters where id = ?", String.class, matterId);
        Set<UUID> who = new LinkedHashSet<>(jdbc.query("""
                select distinct u.id from users u join user_roles ur on ur.user_id = u.id
                join role_permissions rp on rp.role_id = ur.role_id join permissions p on p.id = rp.permission_id
                where p.code = 'CONFLICT_REVIEW' and u.status = 'ACTIVE'
                union select a.user_id from matter_assignments a where a.matter_id = ? and a.role = 'LEAD'
                """, (rs, i) -> rs.getObject(1, UUID.class), matterId));
        for (UUID u : who) {
            notifications.notifyUser(u, "CONFLICT_WATCH", "A party added to matter " + ref + " resembles another client. Run a new conflict check.", "/conflicts");
        }
        audit.record("CONFLICT_PARTY_FLAGGED", "MATTER", matterId.toString(), Map.of("told", who.size()));
        return true;
    }

    // ---- internals -----------------------------------------------------------------------------------------

    private int match(UUID checkId, UUID subjectId, String name, String identifier) {
        int count = 0;
        // clients: identifier equality or similar name
        count += jdbc.update("""
                insert into conflict_matches (check_id, subject_id, entity_type, entity_id, matched_name, matched_field,
                                              client_reference, score)
                select ?, ?, 'CLIENT', c.id, c.display_name,
                       case when ?::text is not null and (lower(c.national_id) = lower(?::text)
                            or lower(c.registration_number) = lower(?::text)) then 'IDENTIFIER' else 'NAME' end,
                       c.reference,
                       case when ?::text is not null and (lower(c.national_id) = lower(?::text)
                            or lower(c.registration_number) = lower(?::text)) then 1.0
                            else similarity(lower(c.display_name), lower(?)) end
                from clients c
                where similarity(lower(c.display_name), lower(?)) >= ?
                   or (?::text is not null and (lower(c.national_id) = lower(?::text)
                        or lower(c.registration_number) = lower(?::text)))
                """, checkId, subjectId, identifier, identifier, identifier, identifier, identifier, identifier,
                name, name, NAME_THRESHOLD, identifier, identifier, identifier);
        // contact persons at corporate clients
        count += jdbc.update("""
                insert into conflict_matches (check_id, subject_id, entity_type, entity_id, matched_name, matched_field,
                                              client_reference, score)
                select ?, ?, 'CLIENT_CONTACT', k.id, k.full_name, 'NAME', c.reference,
                       similarity(lower(k.full_name), lower(?))
                from client_contacts k join clients c on c.id = k.client_id
                where similarity(lower(k.full_name), lower(?)) >= ?
                """, checkId, subjectId, name, name, NAME_THRESHOLD);
        // parties on existing matters (opposing parties, related organisations ...)
        count += jdbc.update("""
                insert into conflict_matches (check_id, subject_id, entity_type, entity_id, matched_name, matched_field,
                                              client_reference, matter_reference, score)
                select ?, ?, 'MATTER_PARTY', p.id, p.name, 'NAME', c.reference, m.reference,
                       similarity(lower(p.name), lower(?))
                from matter_parties p join matters m on m.id = p.matter_id join clients c on c.id = m.client_id
                where similarity(lower(p.name), lower(?)) >= ?
                """, checkId, subjectId, name, name, NAME_THRESHOLD);
        return count;
    }

    private void visible(UUID id) {
        boolean ok = !jdbc.query("select requested_by from conflict_checks where id = ?",
                (rs, i) -> rs.getObject(1, UUID.class), id).stream()
                .filter(owner -> CurrentUser.has("CONFLICT_REVIEW") || owner.equals(CurrentUser.require().id()))
                .toList().isEmpty();
        if (!ok) throw ApiException.notFound("Conflict check");
    }

    private CheckDetail detail(UUID id) {
        visible(id);
        var subjects = jdbc.query("select id, name, role, identifier from conflict_subjects where check_id = ? order by name",
                (rs, i) -> new SubjectDto(rs.getObject(1, UUID.class), rs.getString(2),
                        SubjectRole.valueOf(rs.getString(3)), rs.getString(4)), id);
        var matches = jdbc.query("""
                select m.id, m.subject_id, s.name as subject_name, m.entity_type, m.entity_id, m.matched_name,
                       m.matched_field, m.client_reference, m.matter_reference, m.score
                from conflict_matches m join conflict_subjects s on s.id = m.subject_id
                where m.check_id = ? order by m.score desc, m.matched_name
                """, (rs, i) -> new MatchDto(rs.getObject("id", UUID.class), rs.getObject("subject_id", UUID.class),
                rs.getString("subject_name"), rs.getString("entity_type"), rs.getObject("entity_id", UUID.class),
                rs.getString("matched_name"), rs.getString("matched_field"), rs.getString("client_reference"),
                rs.getString("matter_reference"), rs.getDouble("score")), id);
        return jdbc.query("""
                select c.id, c.reference, c.purpose, c.status, c.decision, c.review_notes, c.reviewed_at, c.created_at,
                       r.full_name as requester, v.full_name as reviewer
                from conflict_checks c join users r on r.id = c.requested_by left join users v on v.id = c.reviewed_by
                where c.id = ?
                """, rs -> {
            if (!rs.next()) throw ApiException.notFound("Conflict check");
            Timestamp reviewed = rs.getTimestamp("reviewed_at");
            String decision = rs.getString("decision");
            return new CheckDetail(id, rs.getString("reference"), rs.getString("purpose"), rs.getString("status"),
                    decision == null ? null : Decision.valueOf(decision), rs.getString("requester"),
                    rs.getString("reviewer"), reviewed == null ? null : reviewed.toInstant(),
                    rs.getString("review_notes"), subjects, matches, rs.getTimestamp("created_at").toInstant());
        }, id);
    }

    private static String blank(String s) { return s == null || s.isBlank() ? null : s.trim(); }

    /** Used by callers that must reject an unknown check id with a clear 400. */
    @Transactional(readOnly = true)
    public void requireExists(UUID id) {
        if (jdbc.query(SELECT_ID_FROM_CHECKS, (rs, i) -> 1, id).isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "CONFLICT_CHECK_NOT_FOUND", "Conflict check not found");
        }
    }
}
