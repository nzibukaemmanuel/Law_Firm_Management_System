package rw.lexora.portal;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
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
import rw.lexora.notification.NotificationService;

/**
 * Open appointment times. Staff publish them; a client picks one and it is booked immediately, so nobody has to wait for
 * a reply. A slot can only be taken once: booking is one conditional update, so two clients clicking at the same time
 * cannot both get it. The booking appears on the calendar of the person who owns the slot.
 */
@Service
@Transactional
public class AppointmentSlotService {
    public record Slot(UUID id, Instant startsAt, Instant endsAt, String location, String status, String owner, String clientName) {}

    /** What a client is offered. The lawyer is named only when they work on one of the client's matters. */
    public record OpenSlot(UUID id, Instant startsAt, Instant endsAt, String location, String with) {}

    public record Booked(UUID appointmentId, Instant startsAt, Instant endsAt, String location) {}

    private static final Set<Integer> LENGTHS = Set.of(15, 30, 45, 60, 90);
    private static final int MAX_SLOTS_PER_DAY_BATCH = 16;
    private static final int MAX_UPCOMING_PER_CLIENT = 5;
    private static final Duration LEAD = Duration.ofHours(2);
    private static final Duration CANCEL_NOTICE = Duration.ofHours(24);

    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final NotificationService notifications;

    public AppointmentSlotService(JdbcTemplate jdbc, AuditService audit, NotificationService notifications) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.notifications = notifications;
    }

    // ---- staff ---------------------------------------------------------------------------------------------

    /** Makes back-to-back slots between two times on one day, in Kigali time, for the signed-in staff member. */
    public List<Slot> publish(LocalDate date, LocalTime from, LocalTime to, int minutes, String location) {
        if (!LENGTHS.contains(minutes)) throw ApiException.badRequest("INVALID_LENGTH", "Choose 15, 30, 45, 60 or 90 minutes");
        if (!to.isAfter(from)) throw ApiException.badRequest("INVALID_RANGE", "The end must be after the start");
        if (Duration.between(from, to).toHours() > 10) throw ApiException.badRequest("INVALID_RANGE", "Open at most 10 hours at a time");
        ZonedDateTime first = date.atTime(from).atZone(MatterService.FIRM_ZONE);
        if (first.toInstant().isBefore(Instant.now())) throw ApiException.badRequest("INVALID_TIME", "Choose a time in the future");
        if (date.isAfter(LocalDate.now(MatterService.FIRM_ZONE).plusDays(180))) {
            throw ApiException.badRequest("INVALID_TIME", "Open times can be published at most 6 months ahead");
        }
        UUID me = CurrentUser.require().id();
        List<Instant[]> windows = new ArrayList<>();
        ZonedDateTime end = date.atTime(to).atZone(MatterService.FIRM_ZONE);
        for (ZonedDateTime s = first; !s.plusMinutes(minutes).isAfter(end); s = s.plusMinutes(minutes)) {
            windows.add(new Instant[] {s.toInstant(), s.plusMinutes(minutes).toInstant()});
        }
        if (windows.isEmpty()) throw ApiException.badRequest("INVALID_RANGE", "That window is shorter than one appointment");
        if (windows.size() > MAX_SLOTS_PER_DAY_BATCH) {
            throw ApiException.badRequest("TOO_MANY", "That would make more than " + MAX_SLOTS_PER_DAY_BATCH + " times at once");
        }
        Boolean clash = jdbc.queryForObject("""
                select exists (select 1 from appointment_slots where owner_id = ? and status <> 'CANCELLED'
                               and starts_at < ? and ends_at > ?)
                """, Boolean.class, me, Timestamp.from(windows.get(windows.size() - 1)[1]), Timestamp.from(windows.get(0)[0]));
        if (Boolean.TRUE.equals(clash)) {
            throw new ApiException(HttpStatus.CONFLICT, "SLOT_OVERLAP", "You already have open times that overlap this window");
        }
        List<UUID> ids = new ArrayList<>();
        for (Instant[] w : windows) {
            ids.add(jdbc.queryForObject("insert into appointment_slots (owner_id, starts_at, ends_at, location) values (?, ?, ?, ?) returning id",
                    UUID.class, me, Timestamp.from(w[0]), Timestamp.from(w[1]), location == null || location.isBlank() ? null : location.trim()));
        }
        audit.record("APPOINTMENT_SLOTS_PUBLISHED", "APPOINTMENT_SLOT", ids.get(0).toString(), Map.of("count", ids.size()));
        return upcoming(true).stream().filter(s -> ids.contains(s.id())).toList();
    }

    @Transactional(readOnly = true)
    public List<Slot> upcoming(boolean mineOnly) {
        UUID me = CurrentUser.require().id();
        return jdbc.query("""
                select s.id, s.starts_at, s.ends_at, s.location, s.status, o.full_name,
                       coalesce(c.company_name, trim(coalesce(c.first_name,'') || ' ' || coalesce(c.last_name,'')))
                from appointment_slots s join users o on o.id = s.owner_id left join clients c on c.id = s.booked_by_client
                where s.ends_at > now() and s.status <> 'CANCELLED' and (? = false or s.owner_id = ?)
                order by s.starts_at limit 300
                """, (rs, i) -> new Slot(rs.getObject(1, UUID.class), rs.getTimestamp(2).toInstant(), rs.getTimestamp(3).toInstant(),
                rs.getString(4), rs.getString(5), rs.getString(6), rs.getString(7)), mineOnly, me);
    }

    /** Takes a time away. A booked one needs a reason: the client is told, the visit is cancelled and they can book again. */
    public void cancel(UUID slotId, String reason) {
        var s = jdbc.query("select owner_id, status, request_id from appointment_slots where id = ? for update",
                rs -> rs.next() ? new Object[] {rs.getObject(1, UUID.class), rs.getString(2), rs.getObject(3, UUID.class)} : null, slotId);
        if (s == null) throw ApiException.notFound("Time");
        if (!CurrentUser.require().id().equals(s[0]) && !CurrentUser.has("SETTINGS_MANAGE")) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Only the person who published this time can cancel it");
        }
        if ("CANCELLED".equals(s[1])) throw new ApiException(HttpStatus.CONFLICT, "ALREADY_CANCELLED", "This time is already cancelled");
        if ("BOOKED".equals(s[1])) {
            if (reason == null || reason.isBlank()) throw ApiException.badRequest("REASON_REQUIRED", "Say why, so the client can be told");
            release((UUID) s[2], reason.trim(), true);
        }
        jdbc.update("update appointment_slots set status = 'CANCELLED' where id = ?", slotId);
        audit.record("APPOINTMENT_SLOT_CANCELLED", "APPOINTMENT_SLOT", slotId.toString(), Map.of("wasBooked", "BOOKED".equals(s[1])));
    }

    // ---- client --------------------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<OpenSlot> openFor(UUID clientId) {
        return jdbc.query("""
                select s.id, s.starts_at, s.ends_at, s.location,
                       case when exists (select 1 from matter_assignments a join matters m on m.id = a.matter_id
                                         where a.user_id = s.owner_id and m.client_id = ?) then o.full_name end
                from appointment_slots s join users o on o.id = s.owner_id
                where s.status = 'OPEN' and s.starts_at > now() + make_interval(mins => ?)
                order by s.starts_at limit 100
                """, (rs, i) -> new OpenSlot(rs.getObject(1, UUID.class), rs.getTimestamp(2).toInstant(), rs.getTimestamp(3).toInstant(),
                rs.getString(4), rs.getString(5)), clientId, (int) LEAD.toMinutes());
    }

    public Booked book(UUID clientId, UUID clientUserId, UUID slotId, String topic, String note, UUID matterId) {
        if (matterId != null && !Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists (select 1 from matters where id = ? and client_id = ?)", Boolean.class, matterId, clientId))) {
            throw ApiException.notFound("Matter");
        }
        Integer upcoming = jdbc.queryForObject("""
                select count(*) from appointment_requests where client_id = ? and status in ('PENDING','CONFIRMED') and preferred_start > now()
                """, Integer.class, clientId);
        if (upcoming != null && upcoming >= MAX_UPCOMING_PER_CLIENT) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_UPCOMING",
                    "You already have several appointments coming up. Please cancel one or wait until it has passed.");
        }
        // One conditional update: only one client can ever win a given time.
        var slot = jdbc.query("""
                update appointment_slots set status = 'BOOKED', booked_by_client = ?
                where id = ? and status = 'OPEN' and starts_at > now() + make_interval(mins => ?)
                returning owner_id, starts_at, ends_at, location
                """, rs -> rs.next() ? new Object[] {rs.getObject(1, UUID.class), rs.getTimestamp(2).toInstant(),
                rs.getTimestamp(3).toInstant(), rs.getString(4)} : null, clientId, slotId, (int) LEAD.toMinutes());
        if (slot == null) {
            throw new ApiException(HttpStatus.CONFLICT, "SLOT_TAKEN", "Sorry, that time was just taken. Please choose another.");
        }
        UUID owner = (UUID) slot[0];
        Instant start = (Instant) slot[1];
        Instant end = (Instant) slot[2];
        String place = (String) slot[3];
        int minutes = (int) Duration.between(start, end).toMinutes();
        UUID eventId = jdbc.queryForObject("""
                insert into calendar_events (event_type, title, description, matter_id, client_id, starts_at, ends_at, location, created_by)
                values ('APPOINTMENT', 'Client appointment', ?, ?, ?, ?, ?, ?, ?) returning id
                """, UUID.class, topic.trim(), matterId, clientId, Timestamp.from(start), Timestamp.from(end), place, owner);
        jdbc.update("insert into calendar_event_attendees (event_id, user_id) values (?, ?)", eventId, owner);
        UUID requestId = jdbc.queryForObject("""
                insert into appointment_requests (client_id, matter_id, requested_by, preferred_start, duration_minutes, topic, note,
                                                  status, handled_by, handled_at, response_note, event_id)
                values (?, ?, ?, ?, ?, ?, ?, 'CONFIRMED', ?, now(), 'Booked from an open time', ?) returning id
                """, UUID.class, clientId, matterId, clientUserId, Timestamp.from(start), minutes, topic.trim(),
                note == null || note.isBlank() ? null : note.trim(), owner, eventId);
        jdbc.update("update appointment_slots set request_id = ? where id = ?", requestId, slotId);
        notifications.create(owner, "APPOINTMENT_BOOKED", "A client booked one of your open times", "/calendar");
        audit.record("APPOINTMENT_BOOKED", "APPOINTMENT_REQUEST", requestId.toString(), Map.of("slotId", slotId.toString()));
        return new Booked(requestId, start, end, place);
    }

    /** A client gives a booked time back, at least 24 hours before it starts. It becomes available to others again. */
    public void cancelBooking(UUID clientId, UUID requestId) {
        var row = jdbc.query("select status, preferred_start from appointment_requests where id = ? and client_id = ? for update",
                rs -> rs.next() ? new Object[] {rs.getString(1), rs.getTimestamp(2).toInstant()} : null, requestId, clientId);
        if (row == null) throw ApiException.notFound("Appointment");
        if (!"CONFIRMED".equals(row[0])) throw new ApiException(HttpStatus.CONFLICT, "NOT_CONFIRMED", "This appointment is not booked");
        if (((Instant) row[1]).isBefore(Instant.now().plus(CANCEL_NOTICE))) {
            throw new ApiException(HttpStatus.CONFLICT, "TOO_LATE",
                    "It is less than 24 hours before the appointment. Please phone your lawyer to change it.");
        }
        UUID owner = jdbc.query("select owner_id from appointment_slots where request_id = ?",
                rs -> rs.next() ? rs.getObject(1, UUID.class) : null, requestId);
        release(requestId, "Cancelled by the client", false);
        jdbc.update("""
                update appointment_slots set status = case when starts_at > now() + make_interval(mins => ?) then 'OPEN' else 'CANCELLED' end,
                       booked_by_client = null, request_id = null where request_id = ?
                """, (int) LEAD.toMinutes(), requestId);
        if (owner != null) notifications.create(owner, "APPOINTMENT_CANCELLED", "A client cancelled an appointment", "/calendar");
        audit.record("APPOINTMENT_CANCELLED_BY_CLIENT", "APPOINTMENT_REQUEST", requestId.toString(), null);
    }

    /** Turns a booked request into a declined one and cancels its calendar event. */
    private void release(UUID requestId, String note, boolean notifyClient) {
        if (requestId == null) return;
        jdbc.update("update appointment_requests set status = 'DECLINED', response_note = ?, handled_at = now() where id = ?", note, requestId);
        jdbc.update("update calendar_events set status = 'CANCELLED', status_reason = ? where id = (select event_id from appointment_requests where id = ?)",
                note, requestId);
        if (notifyClient) {
            jdbc.query("select requested_by from appointment_requests where id = ?", rs -> {
                notifications.create(rs.getObject(1, UUID.class), "APPOINTMENT_CANCELLED", "The firm cancelled an appointment. See the portal for details.", "/portal");
            }, requestId);
        }
    }
}
