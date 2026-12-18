package rw.lexora.calendar;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.audit.AuditService;
import rw.lexora.calendar.CalendarDtos.*;
import rw.lexora.common.api.ApiException;
import rw.lexora.identity.security.CurrentUser;
import rw.lexora.matters.MatterAccessService;
import rw.lexora.notification.NotificationService;

/**
 * Appointments, hearings, deadlines and meetings.
 * Visibility: the creator, attendees, anyone who can read the linked matter, or MATTER_READ_ALL.
 * Editing: CALENDAR_WRITE and either the creator or someone who can write the linked matter.
 * Hearings and deadlines must belong to a matter, and every attendee must be allowed to see that matter.
 */
@Service
@Transactional
public class CalendarService {
    static final Set<String> TYPES = Set.of("APPOINTMENT", "HEARING", "DEADLINE", "MEETING");
    static final Duration MAX_RANGE = Duration.ofDays(366);

    private final JdbcTemplate jdbc;
    private final MatterAccessService matters;
    private final NotificationService notifications;
    private final AuditService audit;

    public CalendarService(JdbcTemplate jdbc, MatterAccessService matters, NotificationService notifications,
                           AuditService audit) {
        this.jdbc = jdbc;
        this.matters = matters;
        this.notifications = notifications;
        this.audit = audit;
    }

    private record Row(UUID id, String type, UUID matterId, UUID createdBy, String status) {}

    @Transactional(readOnly = true)
    public List<Event> list(Instant from, Instant to, String type, UUID matterId) {
        Instant start = from != null ? from : Instant.now();
        Instant end = to != null ? to : start.plus(Duration.ofDays(30));
        if (!end.isAfter(start) || Duration.between(start, end).compareTo(MAX_RANGE) > 0) {
            throw ApiException.badRequest("INVALID_RANGE", "Choose a range of at most one year");
        }
        UUID me = CurrentUser.require().id();
        boolean all = CurrentUser.has("MATTER_READ_ALL");
        boolean matterRead = CurrentUser.has("MATTER_READ");
        Map<UUID, Boolean> writable = new HashMap<>();
        List<Event> events = jdbc.query("""
                select e.*, m.reference as matter_reference from calendar_events e
                left join matters m on m.id = e.matter_id
                where e.starts_at >= ? and e.starts_at < ?
                  and (?::text is null or e.event_type = ?) and (?::uuid is null or e.matter_id = ?::uuid)
                  and (? = true or e.created_by = ?
                       or exists (select 1 from calendar_event_attendees a where a.event_id = e.id and a.user_id = ?)
                       or (? = true and e.matter_id is not null and exists
                            (select 1 from matter_assignments m where m.matter_id = e.matter_id and m.user_id = ?)))
                order by e.starts_at limit 500
                """, (rs, i) -> map(rs, writable), Timestamp.from(start), Timestamp.from(end),
                type, type, matterId, matterId, all, me, me, matterRead, me);
        return withAttendees(events);
    }

    @Transactional(readOnly = true)
    public Event get(UUID id) {
        requireVisible(id);
        return load(id);
    }

    public Event create(EventRequest req) {
        String type = req.eventType().toUpperCase();
        if (!TYPES.contains(type)) throw ApiException.badRequest("INVALID_TYPE", "Unknown event type");
        if (("HEARING".equals(type) || "DEADLINE".equals(type)) && req.matterId() == null) {
            throw ApiException.badRequest("MATTER_REQUIRED", "Hearings and deadlines must belong to a matter");
        }
        if (req.endsAt() != null && req.endsAt().isBefore(req.startsAt())) {
            throw ApiException.badRequest("INVALID_RANGE", "The end must not be before the start");
        }
        if (req.matterId() != null) matters.requireWritable(req.matterId());
        List<UUID> attendees = distinct(req.attendeeIds());
        validateAttendees(attendees, req.matterId());
        UUID me = CurrentUser.require().id();
        UUID id = jdbc.queryForObject("""
                insert into calendar_events (event_type, title, description, matter_id, client_id, starts_at, ends_at,
                                             location, court, created_by)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?) returning id
                """, UUID.class, type, req.title().trim(), req.description(), req.matterId(), req.clientId(),
                Timestamp.from(req.startsAt()), req.endsAt() == null ? null : Timestamp.from(req.endsAt()),
                req.location(), req.court(), me);
        replaceAttendees(id, attendees);
        attendees.forEach(u -> notifications.notifyUser(u, "EVENT_ADDED", "You were added to a "
                + type.toLowerCase() + " in the calendar", "/calendar"));
        audit.record("CALENDAR_EVENT_CREATED", "CALENDAR_EVENT", id.toString(), Map.of("type", type));
        return load(id);
    }

    public Event update(UUID id, UpdateRequest req) {
        Row row = requireEditable(id);
        List<UUID> attendees = distinct(req.attendeeIds());
        validateAttendees(attendees, row.matterId());
        Set<UUID> before = Set.copyOf(attendeeIds(id));
        jdbc.update("""
                update calendar_events set title = ?, description = ?, location = ?, court = ?, updated_at = now()
                where id = ?
                """, req.title().trim(), req.description(), req.location(), req.court(), id);
        replaceAttendees(id, attendees);
        attendees.stream().filter(u -> !before.contains(u)).forEach(u -> notifications.notifyUser(u, "EVENT_ADDED",
                "You were added to a " + row.type().toLowerCase() + " in the calendar", "/calendar"));
        audit.record("CALENDAR_EVENT_UPDATED", "CALENDAR_EVENT", id.toString(), null);
        return load(id);
    }

    public Event reschedule(UUID id, RescheduleRequest req) {
        Row row = requireEditable(id);
        if (req.endsAt() != null && req.endsAt().isBefore(req.startsAt())) {
            throw ApiException.badRequest("INVALID_RANGE", "The end must not be before the start");
        }
        jdbc.update("""
                update calendar_events set starts_at = ?, ends_at = ?, status_reason = ?, reschedule_count =
                reschedule_count + 1, reminder_sent_at = null, reminder_stage = 0, missed_alerted_at = null, updated_at = now() where id = ?
                """, Timestamp.from(req.startsAt()), req.endsAt() == null ? null : Timestamp.from(req.endsAt()),
                req.reason().trim(), id);
        tell(id, "EVENT_RESCHEDULED", "A " + row.type().toLowerCase() + " was rescheduled");
        audit.record("CALENDAR_EVENT_RESCHEDULED", "CALENDAR_EVENT", id.toString(), null);
        return load(id);
    }

    public Event cancel(UUID id, ReasonRequest req) {
        Row row = requireEditable(id);
        close(id, "CANCELLED", req.reason().trim());
        tell(id, "EVENT_CANCELLED", "A " + row.type().toLowerCase() + " was cancelled");
        audit.record("CALENDAR_EVENT_CANCELLED", "CALENDAR_EVENT", id.toString(), null);
        return load(id);
    }

    public Event complete(UUID id) {
        requireEditable(id);
        close(id, "COMPLETED", null);
        audit.record("CALENDAR_EVENT_COMPLETED", "CALENDAR_EVENT", id.toString(), null);
        return load(id);
    }

    // ---- helpers -----------------------------------------------------------------------------------------

    private void close(UUID id, String status, String reason) {
        jdbc.update("update calendar_events set status = ?, status_reason = ?, updated_at = now() where id = ?",
                status, reason, id);
    }

    private void tell(UUID id, String kind, String title) {
        attendeeIds(id).forEach(u -> notifications.notifyUser(u, kind, title, "/calendar"));
    }

    private List<UUID> distinct(List<UUID> ids) {
        return ids == null ? List.of() : ids.stream().filter(java.util.Objects::nonNull).distinct().toList();
    }

    /** Attendees must be active staff and, for matter events, allowed to see the matter (no side-door disclosure). */
    private void validateAttendees(List<UUID> attendees, UUID matterId) {
        for (UUID u : attendees) {
            Boolean ok = jdbc.queryForObject("""
                    select exists (select 1 from users x where x.id = ? and x.status = 'ACTIVE'
                      and exists (select 1 from user_roles ur join roles r on r.id = ur.role_id
                                  where ur.user_id = x.id and r.code <> 'CLIENT'))
                    """, Boolean.class, u);
            if (!Boolean.TRUE.equals(ok)) throw ApiException.badRequest("INVALID_ATTENDEE", "An attendee cannot be added");
            if (matterId != null && !canSeeMatter(u, matterId)) {
                throw ApiException.badRequest("INVALID_ATTENDEE", "An attendee cannot see this matter");
            }
        }
    }

    private boolean canSeeMatter(UUID userId, UUID matterId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists (select 1 from matter_assignments where matter_id = ? and user_id = ?)
                    or exists (select 1 from user_roles ur join role_permissions rp on rp.role_id = ur.role_id
                               join permissions p on p.id = rp.permission_id
                               where ur.user_id = ? and p.code = 'MATTER_READ_ALL')
                """, Boolean.class, matterId, userId, userId));
    }

    private void replaceAttendees(UUID id, List<UUID> attendees) {
        jdbc.update("delete from calendar_event_attendees where event_id = ?", id);
        attendees.forEach(u -> jdbc.update("insert into calendar_event_attendees (event_id, user_id) values (?, ?)", id, u));
    }

    private List<UUID> attendeeIds(UUID id) {
        return jdbc.query("select user_id from calendar_event_attendees where event_id = ?",
                (rs, i) -> rs.getObject(1, UUID.class), id);
    }

    private Row row(UUID id) {
        List<Row> rows = jdbc.query("select id, event_type, matter_id, created_by, status from calendar_events where id = ?",
                (rs, i) -> new Row(rs.getObject(1, UUID.class), rs.getString(2), rs.getObject(3, UUID.class),
                        rs.getObject(4, UUID.class), rs.getString(5)), id);
        if (rows.isEmpty()) throw ApiException.notFound("Event");
        return rows.get(0);
    }

    private boolean visible(Row r) {
        UUID me = CurrentUser.require().id();
        if (CurrentUser.has("MATTER_READ_ALL") || r.createdBy().equals(me)) return true;
        if (r.matterId() != null && matters.canRead(r.matterId())) return true;
        return attendeeIds(r.id()).contains(me);
    }

    private Row requireVisible(UUID id) {
        Row r = row(id);
        if (!CurrentUser.has("CALENDAR_READ") || !visible(r)) throw ApiException.notFound("Event");
        return r;
    }

    private boolean editable(Row r) {
        if (!CurrentUser.has("CALENDAR_WRITE")) return false;
        if (r.createdBy().equals(CurrentUser.require().id())) return true;
        return r.matterId() != null && matters.canWrite(r.matterId());
    }

    private Row requireEditable(UUID id) {
        Row r = requireVisible(id);
        if (!editable(r)) throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "You may not change this event");
        if (!"SCHEDULED".equals(r.status())) {
            throw new ApiException(HttpStatus.CONFLICT, "INVALID_TRANSITION", "Only scheduled events can be changed");
        }
        return r;
    }

    private Event load(UUID id) {
        List<Event> found = jdbc.query("""
                select e.*, m.reference as matter_reference from calendar_events e
                left join matters m on m.id = e.matter_id where e.id = ?
                """, (rs, i) -> map(rs, new HashMap<>()), id);
        if (found.isEmpty()) throw ApiException.notFound("Event");
        return withAttendees(found).get(0);
    }

    /** One row of calendar_events (plus matter_reference) as an event with no attendees yet. */
    private Event map(ResultSet rs, Map<UUID, Boolean> writable) throws SQLException {
        Row r = new Row(rs.getObject("id", UUID.class), rs.getString("event_type"), rs.getObject("matter_id", UUID.class),
                rs.getObject("created_by", UUID.class), rs.getString("status"));
        boolean canEdit = "SCHEDULED".equals(r.status()) && CurrentUser.has("CALENDAR_WRITE")
                && (r.createdBy().equals(CurrentUser.require().id())
                    || r.matterId() != null && writable.computeIfAbsent(r.matterId(), matters::canWrite));
        return new Event(r.id(), r.type(), rs.getString("title"), rs.getString("description"), r.matterId(),
                rs.getString("matter_reference"), rs.getObject("client_id", UUID.class),
                rs.getTimestamp("starts_at").toInstant(),
                rs.getTimestamp("ends_at") == null ? null : rs.getTimestamp("ends_at").toInstant(),
                rs.getString("location"), rs.getString("court"), r.status(), rs.getInt("reschedule_count"),
                rs.getString("status_reason"), List.of(), canEdit);
    }

    /** Fills in the attendees of every event with a single query (names joined in, no per-event lookups). */
    private List<Event> withAttendees(List<Event> events) {
        if (events.isEmpty()) return events;
        UUID[] ids = events.stream().map(Event::id).toArray(UUID[]::new);
        Map<UUID, List<Attendee>> byEvent = new HashMap<>();
        jdbc.query(con -> {
            var ps = con.prepareStatement("""
                    select a.event_id, a.user_id, u.full_name from calendar_event_attendees a
                    join users u on u.id = a.user_id where a.event_id = any (?)
                    """);
            ps.setArray(1, con.createArrayOf("uuid", ids));
            return ps;
        }, rs -> {
            byEvent.computeIfAbsent(rs.getObject(1, UUID.class), k -> new ArrayList<>())
                    .add(new Attendee(rs.getObject(2, UUID.class), rs.getString(3)));
        });
        return events.stream().map(e -> new Event(e.id(), e.eventType(), e.title(), e.description(), e.matterId(),
                e.matterReference(), e.clientId(), e.startsAt(), e.endsAt(), e.location(), e.court(), e.status(),
                e.rescheduleCount(), e.statusReason(),
                byEvent.getOrDefault(e.id(), List.of()).stream()
                        .sorted(java.util.Comparator.comparing(Attendee::name)).toList(), e.canEdit())).toList();
    }
}
