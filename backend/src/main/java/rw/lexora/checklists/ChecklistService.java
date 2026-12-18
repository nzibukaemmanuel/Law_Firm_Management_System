package rw.lexora.checklists;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.audit.AuditService;
import rw.lexora.checklists.ChecklistDtos.*;
import rw.lexora.common.api.ApiException;
import rw.lexora.identity.security.CurrentUser;
import rw.lexora.matters.MatterAccessService;
import rw.lexora.tasks.TaskDtos.TaskRequest;
import rw.lexora.tasks.TaskService;

/** Standard step lists for matters. Applying one creates ordinary tasks, so every task rule and notice still applies. */
@Service
@Transactional
public class ChecklistService {
    private static final ZoneId FIRM_ZONE = ZoneId.of("Africa/Kigali");
    private static final Set<String> PRIORITIES = Set.of("LOW", "NORMAL", "HIGH", "URGENT");

    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final MatterAccessService access;
    private final TaskService tasks;

    public ChecklistService(JdbcTemplate jdbc, AuditService audit, MatterAccessService access, TaskService tasks) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.access = access;
        this.tasks = tasks;
    }

    @Transactional(readOnly = true)
    public List<Template> list(boolean includeInactive) {
        List<UUID> ids = jdbc.query("select id from checklist_templates" + (includeInactive ? "" : " where active") + " order by lower(name)",
                (rs, i) -> rs.getObject(1, UUID.class));
        return ids.stream().map(this::get).toList();
    }

    @Transactional(readOnly = true)
    public Template get(UUID id) {
        List<Template> t = jdbc.query("select id, name, description, active from checklist_templates where id = ?",
                (rs, i) -> new Template(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getBoolean(4), items(id)), id);
        if (t.isEmpty()) throw ApiException.notFound("Checklist");
        return t.get(0);
    }

    public Template create(TemplateRequest req) {
        List<Item> items = clean(req);
        UUID id = UUID.randomUUID();
        try {
            jdbc.update("insert into checklist_templates (id, name, description, active, created_by) values (?, ?, ?, ?, ?)",
                    id, req.name().trim(), blank(req.description()), req.active() == null || req.active(), CurrentUser.require().id());
        } catch (DuplicateKeyException e) {
            throw ApiException.conflict("A checklist with this name already exists");
        }
        saveItems(id, items);
        audit.record("CHECKLIST_CREATED", "CHECKLIST", id.toString(), Map.of("name", req.name().trim(), "steps", items.size()));
        return get(id);
    }

    public Template update(UUID id, TemplateRequest req) {
        get(id);
        List<Item> items = clean(req);
        try {
            jdbc.update("update checklist_templates set name = ?, description = ?, active = ?, updated_at = now() where id = ?",
                    req.name().trim(), blank(req.description()), req.active() == null || req.active(), id);
        } catch (DuplicateKeyException e) {
            throw ApiException.conflict("A checklist with this name already exists");
        }
        jdbc.update("delete from checklist_template_items where template_id = ?", id);
        saveItems(id, items);
        audit.record("CHECKLIST_UPDATED", "CHECKLIST", id.toString(), Map.of("name", req.name().trim(), "steps", items.size()));
        return get(id);
    }

    @Transactional(readOnly = true)
    public List<Run> runs(UUID matterId) {
        access.requireReadable(matterId);
        return jdbc.query("""
                select r.template_id, t.name, r.task_count, u.full_name, r.applied_at
                from matter_checklist_runs r join checklist_templates t on t.id = r.template_id join users u on u.id = r.applied_by
                where r.matter_id = ? order by r.applied_at desc
                """, (rs, i) -> new Run(rs.getObject(1, UUID.class), rs.getString(2), rs.getInt(3), rs.getString(4), rs.getTimestamp(5).toInstant()), matterId);
    }

    /** Creates one task per step on the matter, all or none. Returns how many tasks were made. */
    public int apply(UUID matterId, ApplyRequest req) {
        access.requireWritable(matterId);
        Template t = get(req.templateId());
        if (!t.active()) throw ApiException.conflict("This checklist is switched off");
        Integer before = jdbc.queryForObject("select count(*) from matter_checklist_runs where matter_id = ? and template_id = ?", Integer.class, matterId, t.id());
        if (before != null && before > 0 && !Boolean.TRUE.equals(req.again())) {
            throw ApiException.conflict("ALREADY_APPLIED: this checklist was already applied to the matter. Confirm to apply it again.");
        }
        UUID assignee = req.assigneeId() != null ? req.assigneeId() : lead(matterId);
        if (assignee == null) throw ApiException.badRequest("NO_ASSIGNEE", "The matter has no lead lawyer. Choose who the tasks are for.");
        LocalDate today = LocalDate.now(FIRM_ZONE);
        for (Item i : t.items()) {
            tasks.create(new TaskRequest(i.title(), "From the checklist: " + t.name(), matterId, assignee, i.priority(),
                    i.dueInDays() == null ? null : today.plusDays(i.dueInDays())));
        }
        jdbc.update("insert into matter_checklist_runs (matter_id, template_id, task_count, applied_by) values (?, ?, ?, ?)",
                matterId, t.id(), t.items().size(), CurrentUser.require().id());
        audit.record("CHECKLIST_APPLIED", "MATTER", matterId.toString(), Map.of("checklist", t.name(), "tasks", t.items().size()));
        return t.items().size();
    }

    private List<Item> items(UUID templateId) {
        return jdbc.query("select title, due_in_days, priority from checklist_template_items where template_id = ? order by position",
                (rs, i) -> new Item(rs.getString(1), (Integer) rs.getObject(2), rs.getString(3)), templateId);
    }

    private void saveItems(UUID id, List<Item> items) {
        int pos = 1;
        for (Item i : items) {
            jdbc.update("insert into checklist_template_items (template_id, position, title, due_in_days, priority) values (?, ?, ?, ?, ?)",
                    id, pos++, i.title(), i.dueInDays(), i.priority());
        }
    }

    private static List<Item> clean(TemplateRequest req) {
        List<Item> out = new ArrayList<>();
        for (Item i : req.items()) {
            String p = i.priority() == null || i.priority().isBlank() ? "NORMAL" : i.priority().toUpperCase();
            if (!PRIORITIES.contains(p)) throw ApiException.badRequest("INVALID_PRIORITY", "Unknown priority: " + i.priority());
            out.add(new Item(i.title().trim(), i.dueInDays(), p));
        }
        return out;
    }

    private UUID lead(UUID matterId) {
        return jdbc.query("select user_id from matter_assignments where matter_id = ? and role = 'LEAD'", rs -> rs.next() ? rs.getObject(1, UUID.class) : null, matterId);
    }

    private static String blank(String s) { return s == null || s.isBlank() ? null : s.trim(); }
}
