package rw.lexora.matters;

import java.time.LocalDate;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.audit.AuditService;
import rw.lexora.common.api.ApiException;
import rw.lexora.identity.security.CurrentUser;
import rw.lexora.matters.MatterDtos.ActivityEntry;
import rw.lexora.matters.MatterDtos.EventRequest;
import rw.lexora.matters.MatterDtos.TimelineEntry;
import rw.lexora.matters.MatterRepositories.MatterEventRepository;
import rw.lexora.matters.MatterRepositories.MatterStatusHistoryRepository;

/** Timeline (status history + events), privileged notes and activity feed of a matter. */
@Service
@Transactional
public class MatterTimelineService {
    private static final String ENTITY = "MATTER";
    private final MatterStatusHistoryRepository history;
    private final MatterEventRepository events;
    private final MatterAccessService access;
    private final AuditService audit;
    private final JdbcTemplate jdbc;

    public MatterTimelineService(MatterStatusHistoryRepository history, MatterEventRepository events,
                                 MatterAccessService access, AuditService audit, JdbcTemplate jdbc) {
        this.history = history;
        this.events = events;
        this.access = access;
        this.audit = audit;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public List<TimelineEntry> timeline(UUID id) {
        access.requireReadable(id);
        boolean privilegedOk = CurrentUser.has("LEGAL_NOTES_READ");
        Map<UUID, String> names = userNames();
        List<TimelineEntry> out = new ArrayList<>();
        for (MatterStatusHistory h : history.findByMatterIdOrderByChangedAtDesc(id)) {
            String title = h.getFromStatus() == null ? "Matter opened as " + h.getToStatus()
                    : "Status changed from " + h.getFromStatus() + " to " + h.getToStatus();
            out.add(new TimelineEntry("STATUS", h.getId(), h.getChangedAt(), null, "STATUS_CHANGE", title,
                    h.getReason(), false, names.get(h.getChangedBy())));
        }
        for (MatterEvent e : events.findByMatterIdOrderByEventDateDescCreatedAtDesc(id)) {
            if (e.isPrivileged() && !privilegedOk) continue;
            out.add(eventEntry(e, names));
        }
        out.addAll(assignments(id, names));
        if (CurrentUser.has("CALENDAR_READ")) out.addAll(calendar(id));
        if (CurrentUser.has("TASK_READ")) out.addAll(tasks(id));
        if (CurrentUser.has("DOCUMENT_READ")) out.addAll(documents(id));
        out.sort(Comparator.comparing(TimelineEntry::at).reversed());
        return out;
    }

    /** Who was put on the matter, and when. */
    private List<TimelineEntry> assignments(UUID id, Map<UUID, String> names) {
        return jdbc.query("""
                select a.id, a.assigned_at, a.role, u.full_name, a.assigned_by from matter_assignments a join users u on u.id = a.user_id
                where a.matter_id = ?
                """, (rs, i) -> new TimelineEntry("ASSIGNMENT", rs.getObject(1, UUID.class), rs.getTimestamp(2).toInstant(), null, "ASSIGNMENT",
                rs.getString(4) + " assigned as " + rs.getString(3).toLowerCase() + " lawyer", null, false, names.get(rs.getObject(5, UUID.class))), id);
    }

    /** A task appears when it was set and again when it was finished. */
    private List<TimelineEntry> tasks(UUID id) {
        List<TimelineEntry> out = new ArrayList<>(jdbc.query("""
                select t.id, t.created_at, t.title, t.due_date, t.priority, u.full_name, c.full_name
                from tasks t join users u on u.id = t.assignee_id join users c on c.id = t.created_by where t.matter_id = ? and t.status <> 'CANCELLED'
                """, (rs, i) -> new TimelineEntry("TASK", rs.getObject(1, UUID.class), rs.getTimestamp(2).toInstant(), null, "TASK_SET",
                "Task set: " + rs.getString(3), "For " + rs.getString(6) + (rs.getDate(4) == null ? "" : ", due " + rs.getDate(4).toLocalDate()),
                false, rs.getString(7)), id));
        out.addAll(jdbc.query("""
                select t.id, t.completed_at, t.title, u.full_name from tasks t join users u on u.id = t.assignee_id
                where t.matter_id = ? and t.status = 'DONE' and t.completed_at is not null
                """, (rs, i) -> new TimelineEntry("TASK", rs.getObject(1, UUID.class), rs.getTimestamp(2).toInstant(), null, "TASK_DONE",
                "Task completed: " + rs.getString(3), null, false, rs.getString(4)), id));
        return out;
    }

    /** Documents added to the matter; confidential ones are left out so the timeline never shows more than the document list would. */
    private List<TimelineEntry> documents(UUID id) {
        return jdbc.query("""
                select d.id, d.created_at, d.title, u.full_name from documents d join users u on u.id = d.created_by
                where d.matter_id = ? and d.status = 'ACTIVE' and d.confidentiality in ('GENERAL','INTERNAL')
                """, (rs, i) -> new TimelineEntry("DOCUMENT", rs.getObject(1, UUID.class), rs.getTimestamp(2).toInstant(), null, "DOCUMENT_ADDED",
                "Document added: " + rs.getString(3), null, false, rs.getString(4)), id);
    }

    /** Hearings, deadlines, meetings and appointments of the matter, past and coming. */
    private List<TimelineEntry> calendar(UUID id) {
        return jdbc.query("""
                select e.id, e.starts_at, e.event_type, e.title, e.status, e.court, e.location, u.full_name
                from calendar_events e join users u on u.id = e.created_by where e.matter_id = ? and e.status <> 'CANCELLED'
                """, (rs, i) -> new TimelineEntry("CALENDAR", rs.getObject(1, UUID.class), rs.getTimestamp(2).toInstant(),
                rs.getTimestamp(2).toInstant().atZone(MatterService.FIRM_ZONE).toLocalDate(), rs.getString(3), rs.getString(4),
                ("COMPLETED".equals(rs.getString(5)) ? "Completed" : "Scheduled")
                        + (rs.getString(6) == null ? "" : " - " + rs.getString(6)) + (rs.getString(7) == null ? "" : " - " + rs.getString(7)),
                false, rs.getString(8)), id);
    }

    @Transactional(readOnly = true)
    public List<ActivityEntry> activity(UUID id) {
        access.requireReadable(id);
        return jdbc.query("""
                select action, actor_email, occurred_at from audit_log
                where entity_type = 'MATTER' and entity_id = ? order by occurred_at desc limit 100
                """, (rs, i) -> new ActivityEntry(rs.getString("action"), rs.getString("actor_email"),
                rs.getTimestamp("occurred_at").toInstant(), null), id.toString());
    }

    public TimelineEntry addEvent(UUID matterId, EventRequest req) {
        access.requireWritable(matterId);
        boolean privileged = req.privileged() == null || req.privileged();
        if (privileged && !CurrentUser.has("LEGAL_NOTES_WRITE")) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN",
                    "Only lawyers may record privileged notes; mark the entry as non-privileged instead");
        }
        MatterEvent e = new MatterEvent();
        e.setMatterId(matterId);
        e.setType(req.type());
        e.setTitle(req.title().trim());
        e.setBody(req.body() == null || req.body().isBlank() ? null : req.body().trim());
        e.setEventDate(req.eventDate() == null ? LocalDate.now(MatterService.FIRM_ZONE) : req.eventDate());
        e.setPrivileged(privileged);
        e.setCreatedBy(CurrentUser.require().id());
        e = events.save(e);
        // Never put the note's content into the audit trail.
        audit.record("MATTER_EVENT_ADDED", ENTITY, matterId.toString(),
                Map.of("type", req.type().name(), "privileged", privileged));
        return eventEntry(e, userNames());
    }

    /** Appends a status-history row; called by the matter service inside its own transaction. */
    void recordStatus(UUID matterId, MatterStatus from, MatterStatus to, String reason) {
        MatterStatusHistory h = new MatterStatusHistory();
        h.setMatterId(matterId);
        h.setFromStatus(from);
        h.setToStatus(to);
        h.setReason(reason);
        h.setChangedBy(CurrentUser.require().id());
        history.save(h);
    }

    Map<UUID, String> userNames() {
        return jdbc.query("select id, full_name from users", rs -> {
            Map<UUID, String> map = new HashMap<>();
            while (rs.next()) map.put(rs.getObject(1, UUID.class), rs.getString(2));
            return map;
        });
    }

    private TimelineEntry eventEntry(MatterEvent e, Map<UUID, String> names) {
        return new TimelineEntry("EVENT", e.getId(), e.getCreatedAt(), e.getEventDate(), e.getType().name(),
                e.getTitle(), e.getBody(), e.isPrivileged(), names.get(e.getCreatedBy()));
    }
}
