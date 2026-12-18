package rw.lexora.audit;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Read-only view over the append-only audit trail. Nothing here can change a record. */
@Service
public class AuditQueryService {
    public static final int MAX_PAGE_SIZE = 100;
    public static final int MAX_EXPORT_ROWS = 5000;

    public record Entry(long id, String occurredAt, String actorEmail, String action, String entityType,
                        String entityId, String outcome, String ipAddress, String details) {}

    public record Page(List<Entry> items, long total, int page, int size) {}

    public record Filter(String actor, String action, String entityType, String entityId, String outcome,
                         LocalDate from, LocalDate to, String q) {}

    private final JdbcTemplate jdbc;

    public AuditQueryService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Escapes LIKE wildcards so a typed % or _ is searched literally. */
    static String like(String s) {
        return "%" + s.trim().toLowerCase().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
    }

    private static boolean has(String s) { return s != null && !s.isBlank(); }

    public Page search(Filter f, int page, int size) {
        return search(f, page, size, MAX_PAGE_SIZE);
    }

    private Page search(Filter f, int page, int size, int cap) {
        int sz = Math.min(Math.max(size, 1), cap);
        int pg = Math.max(page, 0);
        var where = new StringBuilder(" where 1=1");
        var args = new ArrayList<Object>();
        if (has(f.actor())) { where.append(" and lower(actor_email) like ? escape '\\'"); args.add(like(f.actor())); }
        if (has(f.action())) { where.append(" and lower(action) like ? escape '\\'"); args.add(like(f.action())); }
        if (has(f.entityType())) { where.append(" and upper(entity_type) = upper(?)"); args.add(f.entityType().trim()); }
        if (has(f.entityId())) { where.append(" and entity_id = ?"); args.add(f.entityId().trim()); }
        if (has(f.outcome())) { where.append(" and upper(outcome) = upper(?)"); args.add(f.outcome().trim()); }
        if (f.from() != null) { where.append(" and occurred_at >= ?"); args.add(Timestamp.from(f.from().atStartOfDay().toInstant(ZoneOffset.UTC))); }
        if (f.to() != null) { where.append(" and occurred_at < ?"); args.add(Timestamp.from(f.to().plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC))); }
        if (has(f.q())) {
            where.append(" and (lower(action) like ? escape '\\' or lower(coalesce(actor_email,'')) like ? escape '\\'"
                    + " or lower(coalesce(entity_type,'')) like ? escape '\\' or coalesce(entity_id,'') = ?"
                    + " or lower(coalesce(details::text,'')) like ? escape '\\')");
            String l = like(f.q());
            args.add(l); args.add(l); args.add(l); args.add(f.q().trim()); args.add(l);
        }
        Long total = jdbc.queryForObject("select count(*) from audit_log" + where, Long.class, args.toArray());
        var pageArgs = new ArrayList<>(args);
        pageArgs.add(sz);
        pageArgs.add((long) pg * sz);
        List<Entry> rows = jdbc.query("""
                select id, occurred_at, actor_email, action, entity_type, entity_id, outcome, ip_address, details::text as details
                from audit_log""" + where + " order by occurred_at desc, id desc limit ? offset ?",
                (rs, i) -> new Entry(rs.getLong("id"), rs.getTimestamp("occurred_at").toInstant().toString(),
                        rs.getString("actor_email"), rs.getString("action"), rs.getString("entity_type"),
                        rs.getString("entity_id"), rs.getString("outcome"), rs.getString("ip_address"),
                        rs.getString("details")),
                pageArgs.toArray());
        return new Page(rows, total == null ? 0 : total, pg, sz);
    }

    /** The newest matching entries (at most {@link #MAX_EXPORT_ROWS}) for a spreadsheet. */
    public Page export(Filter f) {
        return search(f, 0, MAX_EXPORT_ROWS, MAX_EXPORT_ROWS);
    }

    /** Distinct values for the filter drop-downs. */
    public record Facets(List<String> actions, List<String> entityTypes) {}

    public Facets facets() {
        return new Facets(
                jdbc.queryForList("select distinct action from audit_log order by 1 limit 500", String.class),
                jdbc.queryForList("select distinct entity_type from audit_log where entity_type is not null order by 1 limit 200", String.class));
    }
}
