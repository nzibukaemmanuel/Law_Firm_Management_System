package rw.lexora.dashboard;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.identity.security.CurrentUser;

/**
 * Real aggregates, scoped by what the caller may see: matter figures follow the same record-level rule as the
 * matter list (assigned matters, or all with MATTER_READ_ALL). Sections the caller has no permission for are
 * omitted rather than shown empty. Tasks and upcoming events come from the Phase 4 modules; finance widgets arrive in Phase 5.
 */
@Service
@Transactional(readOnly = true)
public class DashboardService {
    public record Count(String key, String label, long value) {}

    /** What one lawyer is carrying: open matters, open and overdue tasks, and hearings or deadlines in the next 14 days on their matters. */
    public record Workload(UUID userId, String name, long leadMatters, long supportingMatters,
                           long openTasks, long overdueTasks, long upcomingDeadlines) {}

    public record Activity(String type, String title, String reference, UUID matterId, Instant at) {}

    public record MatterStats(long total, long open, long openedLast30Days, List<Count> byStatus,
                              List<Count> byCategory) {}

    public record ClientStats(long total, long active, long newThisMonth, List<Count> byStatus) {}

    public record Upcoming(UUID id, String eventType, String title, String matterReference, Instant startsAt) {}

    public record TaskStats(long open, long overdue, long dueThisWeek) {}

    public record Dashboard(boolean firmWide, MatterStats matters, ClientStats clients, List<Workload> workload,
                            Long conflictsAwaitingReview, List<Activity> recentActivity, TaskStats myTasks,
                            List<Upcoming> upcoming) {}

    private final NamedParameterJdbcTemplate jdbc;

    public DashboardService(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Dashboard load() {
        boolean all = CurrentUser.has("MATTER_READ_ALL");
        boolean mattersVisible = all || CurrentUser.has("MATTER_READ");
        var p = new MapSqlParameterSource().addValue("all", all).addValue("uid", CurrentUser.require().id());
        boolean firm = CurrentUser.has("FIRM_DASHBOARD_VIEW");
        return new Dashboard(all,
                mattersVisible ? matterStats(p) : null,
                CurrentUser.has("CLIENT_READ") ? clientStats() : null,
                firm ? workload() : null,
                CurrentUser.has("CONFLICT_REVIEW") ? conflictsAwaitingReview() : null,
                mattersVisible ? recentActivity(p) : List.of(),
                CurrentUser.has("TASK_READ") ? myTasks(p) : null,
                CurrentUser.has("CALENDAR_READ") ? upcoming(p) : List.of());
    }

    private static final String VISIBLE = """
            (:all = true or exists (select 1 from matter_assignments a where a.matter_id = m.id and a.user_id = :uid))
            """;

    private MatterStats matterStats(MapSqlParameterSource p) {
        List<Count> byStatus = jdbc.query("select m.status as k, count(*) as n from matters m where " + VISIBLE
                + " group by m.status order by n desc", p, (rs, i) -> new Count(rs.getString("k"),
                label(rs.getString("k")), rs.getLong("n")));
        List<Count> byCategory = jdbc.query("""
                select c.code as k, c.name as label, count(*) as n from matters m
                join matter_categories c on c.id = m.category_id where %s
                group by c.code, c.name order by n desc limit 8
                """.formatted(VISIBLE), p, (rs, i) -> new Count(rs.getString("k"), rs.getString("label"), rs.getLong("n")));
        long total = byStatus.stream().mapToLong(Count::value).sum();
        long open = byStatus.stream().filter(c -> !c.key().equals("CLOSED") && !c.key().equals("ARCHIVED"))
                .mapToLong(Count::value).sum();
        Long recent = jdbc.queryForObject("select count(*) from matters m where " + VISIBLE
                + " and m.opened_on >= current_date - 30", p, Long.class);
        return new MatterStats(total, open, recent == null ? 0 : recent, byStatus, byCategory);
    }

    private ClientStats clientStats() {
        var none = new MapSqlParameterSource();
        List<Count> byStatus = jdbc.query("select status as k, count(*) as n from clients group by status order by n desc",
                none, (rs, i) -> new Count(rs.getString("k"), label(rs.getString("k")), rs.getLong("n")));
        long total = byStatus.stream().mapToLong(Count::value).sum();
        long active = byStatus.stream().filter(c -> c.key().equals("ACTIVE")).mapToLong(Count::value).sum();
        Long fresh = jdbc.queryForObject(
                "select count(*) from clients where created_at >= date_trunc('month', now())", none, Long.class);
        return new ClientStats(total, active, fresh == null ? 0 : fresh, byStatus);
    }

    private List<Workload> workload() {
        return jdbc.query("""
                select u.id, u.full_name,
                       count(*) filter (where a.role = 'LEAD') as lead,
                       count(*) filter (where a.role = 'SUPPORTING') as supporting,
                       (select count(*) from tasks t where t.assignee_id = u.id and t.status in ('OPEN','IN_PROGRESS')) as open_tasks,
                       (select count(*) from tasks t where t.assignee_id = u.id and t.status in ('OPEN','IN_PROGRESS')
                          and t.due_date < current_date) as overdue_tasks,
                       (select count(*) from calendar_events e where e.event_type in ('HEARING','DEADLINE') and e.status = 'SCHEDULED'
                          and e.starts_at >= now() and e.starts_at < now() + interval '14 days'
                          and e.matter_id in (select x.matter_id from matter_assignments x where x.user_id = u.id)) as upcoming
                from matter_assignments a
                join matters m on m.id = a.matter_id and m.status not in ('CLOSED', 'ARCHIVED')
                join users u on u.id = a.user_id
                group by u.id, u.full_name order by overdue_tasks desc, lead desc, supporting desc, u.full_name limit 30
                """, new MapSqlParameterSource(), (rs, i) -> new Workload(rs.getObject("id", UUID.class),
                rs.getString("full_name"), rs.getLong("lead"), rs.getLong("supporting"),
                rs.getLong("open_tasks"), rs.getLong("overdue_tasks"), rs.getLong("upcoming")));
    }

    private Long conflictsAwaitingReview() {
        return jdbc.queryForObject("select count(*) from conflict_checks where status = 'PENDING_REVIEW'",
                new MapSqlParameterSource(), Long.class);
    }

    private List<Activity> recentActivity(MapSqlParameterSource p) {
        // status history only: titles never include privileged note content
        return jdbc.query("""
                select h.matter_id, m.reference, m.title, h.from_status, h.to_status, h.changed_at
                from matter_status_history h join matters m on m.id = h.matter_id
                where %s order by h.changed_at desc limit 10
                """.formatted(VISIBLE), p, (rs, i) -> {
            String from = rs.getString("from_status");
            String title = from == null ? "Opened: " + rs.getString("title")
                    : rs.getString("title") + ": " + label(from) + " to " + label(rs.getString("to_status"));
            return new Activity(from == null ? "MATTER_OPENED" : "STATUS_CHANGED", title, rs.getString("reference"),
                    rs.getObject("matter_id", UUID.class), rs.getTimestamp("changed_at").toInstant());
        });
    }

    private TaskStats myTasks(MapSqlParameterSource p) {
        var q = new MapSqlParameterSource(p.getValues()).addValue("today", java.sql.Date.valueOf(
                java.time.LocalDate.now(rw.lexora.matters.MatterService.FIRM_ZONE)));
        return jdbc.queryForObject("""
                select count(*) as open,
                       count(*) filter (where due_date < :today::date) as overdue,
                       count(*) filter (where due_date >= :today::date and due_date <= :today::date + 7) as week
                from tasks where assignee_id = :uid and status in ('OPEN', 'IN_PROGRESS')
                """, q, (rs, i) -> new TaskStats(rs.getLong("open"), rs.getLong("overdue"), rs.getLong("week")));
    }

    /** Next seven days, limited to events the caller may see (creator, attendee, or readable matter). */
    private List<Upcoming> upcoming(MapSqlParameterSource p) {
        return jdbc.query("""
                select e.id, e.event_type, e.title, m.reference, e.starts_at from calendar_events e
                left join matters m on m.id = e.matter_id
                where e.status = 'SCHEDULED' and e.starts_at >= now() and e.starts_at < now() + interval '7 days'
                  and (:all = true or e.created_by = :uid
                       or exists (select 1 from calendar_event_attendees a where a.event_id = e.id and a.user_id = :uid)
                       or (e.matter_id is not null and exists (select 1 from matter_assignments x
                            where x.matter_id = e.matter_id and x.user_id = :uid)))
                order by e.starts_at limit 8
                """, p, (rs, i) -> new Upcoming(rs.getObject("id", UUID.class), rs.getString("event_type"),
                rs.getString("title"), rs.getString("reference"), rs.getTimestamp("starts_at").toInstant()));
    }

    private static String label(String code) {
        String s = code.replace('_', ' ').toLowerCase();
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
