package rw.lexora.tasks;

import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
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
import rw.lexora.common.api.PageResponse;
import rw.lexora.identity.security.CurrentUser;
import rw.lexora.matters.MatterAccessService;
import rw.lexora.matters.MatterService;
import rw.lexora.notification.NotificationService;
import rw.lexora.tasks.TaskDtos.*;

/**
 * Tasks with assignment and comments.
 * Visibility (needs TASK_READ): the assignee, the creator, or anyone who can read the linked matter.
 * Editing the task itself: TASK_WRITE and the creator or someone who can write the matter.
 * The assignee can always change the status of, and comment on, their own task.
 */
@Service
@Transactional
public class TaskService {
    static final Set<String> STATUSES = Set.of("OPEN", "IN_PROGRESS", "DONE", "CANCELLED");
    static final Set<String> PRIORITIES = Set.of("LOW", "NORMAL", "HIGH", "URGENT");

    private final JdbcTemplate jdbc;
    private final MatterAccessService matters;
    private final NotificationService notifications;
    private final AuditService audit;

    public TaskService(JdbcTemplate jdbc, MatterAccessService matters, NotificationService notifications,
                       AuditService audit) {
        this.jdbc = jdbc;
        this.matters = matters;
        this.notifications = notifications;
        this.audit = audit;
    }

    private record Row(UUID id, UUID matterId, UUID assigneeId, UUID createdBy, String status) {}

    private static final String TASK_SELECT = """
            select t.*, m.reference as matter_reference, a.full_name as assignee_name, c.full_name as creator_name
            from tasks t left join matters m on m.id = t.matter_id
            join users a on a.id = t.assignee_id join users c on c.id = t.created_by""";

    private static final String TASK_ORDER =
            " order by (t.status in ('DONE','CANCELLED')), t.due_date nulls last, t.created_at desc";

    /** A WHERE clause with its arguments, shared by the plain list and the paged list. */
    private record Filter(String where, List<Object> args) {}

    private Filter filter(String scope, String status, UUID matterId, boolean overdueOnly, String priority,
                          LocalDate dueFrom, LocalDate dueTo, String q) {
        if (priority != null && !PRIORITIES.contains(priority)) throw ApiException.badRequest("INVALID_PRIORITY", "Unknown priority");
        if (dueFrom != null && dueTo != null && dueTo.isBefore(dueFrom)) throw ApiException.badRequest("INVALID_RANGE", "The end date is before the start date");
        UUID me = CurrentUser.require().id();
        StringBuilder w = new StringBuilder(" where true");
        List<Object> args = new ArrayList<>();
        if (status != null) { w.append(" and t.status = ?"); args.add(status); }
        if (matterId != null) { w.append(" and t.matter_id = ?"); args.add(matterId); }
        if (overdueOnly) {
            w.append(" and t.due_date < ? and t.status in ('OPEN','IN_PROGRESS')");
            args.add(Date.valueOf(LocalDate.now(MatterService.FIRM_ZONE)));
        }
        if (priority != null) { w.append(" and t.priority = ?"); args.add(priority); }
        if (dueFrom != null) { w.append(" and t.due_date >= ?"); args.add(Date.valueOf(dueFrom)); }
        if (dueTo != null) { w.append(" and t.due_date <= ?"); args.add(Date.valueOf(dueTo)); }
        String mode = scope == null ? "mine" : scope.toLowerCase();
        if ("mine".equals(mode)) { w.append(" and t.assignee_id = ?"); args.add(me); }
        else if ("created".equals(mode)) { w.append(" and t.created_by = ?"); args.add(me); }
        else if (CurrentUser.has("MATTER_READ_ALL")) {
            w.append(" and (t.assignee_id = ? or t.created_by = ? or t.matter_id is not null)"); args.add(me); args.add(me);
        } else if (CurrentUser.has("MATTER_READ")) {
            w.append(" and (t.assignee_id = ? or t.created_by = ? or (t.matter_id is not null and exists ("
                    + "select 1 from matter_assignments x where x.matter_id = t.matter_id and x.user_id = ?)))");
            args.add(me); args.add(me); args.add(me);
        } else { w.append(" and (t.assignee_id = ? or t.created_by = ?)"); args.add(me); args.add(me); }
        // Search: every word must appear somewhere in the task's text (at most 8 words).
        if (q != null) {
            String[] words = q.trim().toLowerCase().split("\\s+");
            for (int i = 0; i < Math.min(words.length, 8); i++) {
                if (words[i].isEmpty()) continue;
                w.append(" and lower(coalesce(t.title,'') || ' ' || coalesce(t.description,'') || ' ' || coalesce(m.reference,'')"
                        + " || ' ' || a.full_name || ' ' || c.full_name || ' ' || t.priority || ' ' || replace(t.status,'_',' ')) like ? escape '\\'");
                args.add("%" + words[i].replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%");
            }
        }
        return new Filter(w.toString(), args);
    }

    @Transactional(readOnly = true)
    public List<Task> list(String scope, String status, UUID matterId, boolean overdueOnly, String priority, LocalDate dueFrom, LocalDate dueTo) {
        Filter f = filter(scope, status, matterId, overdueOnly, priority, dueFrom, dueTo, null);
        LocalDate today = LocalDate.now(MatterService.FIRM_ZONE);
        Map<UUID, Boolean> writable = new HashMap<>();
        return jdbc.query(TASK_SELECT + f.where() + TASK_ORDER + " limit 300", (rs, i) -> map(rs, today, writable),
                f.args().toArray());
    }

    /** One page of tasks, newest rules as {@link #list}; {@code q} searches title, description, matter, people, priority, status. */
    @Transactional(readOnly = true)
    public PageResponse<Task> page(String scope, String status, UUID matterId, boolean overdueOnly, String priority,
                                   LocalDate dueFrom, LocalDate dueTo, String q, int page, int size) {
        if (page < 0 || size < 1 || size > 100) throw ApiException.badRequest("INVALID_PAGE", "Page must be 0 or more and size 1 to 100");
        Filter f = filter(scope, status, matterId, overdueOnly, priority, dueFrom, dueTo, q);
        LocalDate today = LocalDate.now(MatterService.FIRM_ZONE);
        Map<UUID, Boolean> writable = new HashMap<>();
        Long total = jdbc.queryForObject("select count(*) from tasks t left join matters m on m.id = t.matter_id"
                + " join users a on a.id = t.assignee_id join users c on c.id = t.created_by" + f.where(), Long.class,
                f.args().toArray());
        List<Object> args = new ArrayList<>(f.args());
        args.add(size);
        args.add((long) page * size);
        List<Task> items = jdbc.query(TASK_SELECT + f.where() + TASK_ORDER + " limit ? offset ?",
                (rs, i) -> map(rs, today, writable), args.toArray());
        long count = total == null ? 0 : total;
        return new PageResponse<>(items, page, size, count, (int) ((count + size - 1) / size));
    }

    @Transactional(readOnly = true)
    public TaskDetail get(UUID id) {
        requireVisible(id);
        return new TaskDetail(load(id), comments(id));
    }

    public Task create(TaskRequest req) {
        String priority = req.priority() == null ? "NORMAL" : req.priority().toUpperCase();
        if (!PRIORITIES.contains(priority)) throw ApiException.badRequest("INVALID_PRIORITY", "Unknown priority");
        if (req.matterId() != null) matters.requireWritable(req.matterId());
        requireAssignee(req.assigneeId(), req.matterId());
        UUID id = jdbc.queryForObject("""
                insert into tasks (title, description, matter_id, assignee_id, priority, due_date, created_by)
                values (?, ?, ?, ?, ?, ?, ?) returning id
                """, UUID.class, req.title().trim(), req.description(), req.matterId(), req.assigneeId(), priority,
                req.dueDate() == null ? null : Date.valueOf(req.dueDate()), CurrentUser.require().id());
        notifications.notifyUser(req.assigneeId(), "TASK_ASSIGNED", "A task was assigned to you", "/tasks");
        audit.record("TASK_CREATED", "TASK", id.toString(), Map.of("priority", priority));
        return load(id);
    }

    public Task update(UUID id, TaskRequest req) {
        Row r = requireVisible(id);
        if (!canEdit(r)) throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "You may not edit this task");
        if (req.matterId() != null && !req.matterId().equals(r.matterId())
                || req.matterId() == null && r.matterId() != null) {
            throw ApiException.badRequest("MATTER_LOCKED", "A task cannot be moved to another matter");
        }
        String priority = req.priority() == null ? "NORMAL" : req.priority().toUpperCase();
        if (!PRIORITIES.contains(priority)) throw ApiException.badRequest("INVALID_PRIORITY", "Unknown priority");
        requireAssignee(req.assigneeId(), r.matterId());
        jdbc.update("""
                update tasks set title = ?, description = ?, assignee_id = ?, priority = ?, due_date = ?,
                    reminder_sent_at = case when due_date is distinct from ? then null else reminder_sent_at end,
                    escalated_at = case when due_date is distinct from ? then null else escalated_at end,
                    updated_at = now() where id = ?
                """, req.title().trim(), req.description(), req.assigneeId(), priority,
                req.dueDate() == null ? null : Date.valueOf(req.dueDate()),
                req.dueDate() == null ? null : Date.valueOf(req.dueDate()),
                req.dueDate() == null ? null : Date.valueOf(req.dueDate()), id);
        if (!req.assigneeId().equals(r.assigneeId())) {
            notifications.notifyUser(req.assigneeId(), "TASK_ASSIGNED", "A task was assigned to you", "/tasks");
        }
        audit.record("TASK_UPDATED", "TASK", id.toString(), null);
        return load(id);
    }

    public Task changeStatus(UUID id, StatusRequest req) {
        Row r = requireVisible(id);
        String status = req.status().toUpperCase();
        if (!STATUSES.contains(status)) throw ApiException.badRequest("INVALID_STATUS", "Unknown status");
        if (!canChangeStatus(r)) throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "You may not change this task");
        jdbc.update("""
                update tasks set status = ?, completed_at = case when ? = 'DONE' then now() else null end,
                    updated_at = now() where id = ?
                """, status, status, id);
        if (!r.createdBy().equals(CurrentUser.require().id())) {
            notifications.notifyUser(r.createdBy(), "TASK_STATUS", "A task you created is now "
                    + status.toLowerCase().replace('_', ' '), "/tasks");
        }
        audit.record("TASK_STATUS_CHANGED", "TASK", id.toString(), Map.of("status", status));
        return load(id);
    }

    public Comment comment(UUID id, CommentRequest req) {
        Row r = requireVisible(id);
        UUID me = CurrentUser.require().id();
        UUID cid = jdbc.queryForObject(
                "insert into task_comments (task_id, author_id, body) values (?, ?, ?) returning id",
                UUID.class, id, me, req.body().trim());
        notifications.notifyUser(r.assigneeId(), "TASK_COMMENT", "New comment on a task", "/tasks");
        notifications.notifyUser(r.createdBy(), "TASK_COMMENT", "New comment on a task", "/tasks");
        return comments(id).stream().filter(c -> c.id().equals(cid)).findFirst().orElseThrow();
    }

    // ---- helpers -----------------------------------------------------------------------------------------

    private void requireAssignee(UUID userId, UUID matterId) {
        Boolean ok = jdbc.queryForObject("""
                select exists (select 1 from users u
                  join user_roles ur on ur.user_id = u.id join role_permissions rp on rp.role_id = ur.role_id
                  join permissions p on p.id = rp.permission_id
                  where u.id = ? and u.status = 'ACTIVE' and p.code = 'TASK_READ')
                """, Boolean.class, userId);
        boolean sees = matterId == null || Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists (select 1 from matter_assignments where matter_id = ? and user_id = ?)
                    or exists (select 1 from user_roles ur join role_permissions rp on rp.role_id = ur.role_id
                               join permissions p on p.id = rp.permission_id
                               where ur.user_id = ? and p.code = 'MATTER_READ_ALL')
                """, Boolean.class, matterId, userId, userId));
        if (!Boolean.TRUE.equals(ok) || !sees) {
            throw ApiException.badRequest("INVALID_ASSIGNEE", "This person cannot be assigned the task");
        }
    }

    private Row row(UUID id) {
        List<Row> rows = jdbc.query("select id, matter_id, assignee_id, created_by, status from tasks where id = ?",
                (rs, i) -> new Row(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                        rs.getObject(3, UUID.class), rs.getObject(4, UUID.class), rs.getString(5)), id);
        if (rows.isEmpty()) throw ApiException.notFound("Task");
        return rows.get(0);
    }

    private boolean visible(Row r) {
        UUID me = CurrentUser.require().id();
        return r.assigneeId().equals(me) || r.createdBy().equals(me)
                || r.matterId() != null && matters.canRead(r.matterId());
    }

    private Row requireVisible(UUID id) {
        Row r = row(id);
        if (!CurrentUser.has("TASK_READ") || !visible(r)) throw ApiException.notFound("Task");
        return r;
    }

    private boolean canEdit(Row r) {
        return canEdit(r, new HashMap<>());
    }

    /** {@code writable} caches matter write checks so a list of tasks asks once per matter, not once per task. */
    private boolean canEdit(Row r, Map<UUID, Boolean> writable) {
        if (!CurrentUser.has("TASK_WRITE")) return false;
        return r.createdBy().equals(CurrentUser.require().id())
                || r.matterId() != null && writable.computeIfAbsent(r.matterId(), matters::canWrite);
    }

    private boolean canChangeStatus(Row r) {
        return canChangeStatus(r, new HashMap<>());
    }

    private boolean canChangeStatus(Row r, Map<UUID, Boolean> writable) {
        return r.assigneeId().equals(CurrentUser.require().id()) || canEdit(r, writable);
    }

    private List<Comment> comments(UUID taskId) {
        return jdbc.query("""
                select c.id, c.author_id, u.full_name, c.body, c.created_at from task_comments c
                join users u on u.id = c.author_id where c.task_id = ? order by c.created_at
                """, (rs, i) -> new Comment(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                rs.getString(3), rs.getString(4), rs.getTimestamp(5).toInstant()), taskId);
    }

    private Task load(UUID id) {
        List<Task> found = jdbc.query(TASK_SELECT + " where t.id = ?", (rs, i) -> map(rs, LocalDate.now(MatterService.FIRM_ZONE), new HashMap<>()), id);
        if (found.isEmpty()) throw ApiException.notFound("Task");
        return found.get(0);
    }

    private Task map(ResultSet rs, LocalDate today, Map<UUID, Boolean> writable) throws SQLException {
        UUID id = rs.getObject("id", UUID.class);
        Row r = new Row(id, rs.getObject("matter_id", UUID.class), rs.getObject("assignee_id", UUID.class),
                rs.getObject("created_by", UUID.class), rs.getString("status"));
        LocalDate due = rs.getDate("due_date") == null ? null : rs.getDate("due_date").toLocalDate();
        String st = r.status();
        boolean open = "OPEN".equals(st) || "IN_PROGRESS".equals(st);
        Instant done = rs.getTimestamp("completed_at") == null ? null : rs.getTimestamp("completed_at").toInstant();
        return new Task(id, rs.getString("title"), rs.getString("description"), r.matterId(),
                rs.getString("matter_reference"), r.assigneeId(), rs.getString("assignee_name"), rs.getString("priority"),
                st, due, open && due != null && due.isBefore(today), done, r.createdBy(), rs.getString("creator_name"),
                canEdit(r, writable), canChangeStatus(r, writable), rs.getTimestamp("created_at").toInstant());
    }
}
