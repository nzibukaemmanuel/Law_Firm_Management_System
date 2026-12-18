package rw.lexora.calendar;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.audit.AuditService;
import rw.lexora.common.api.ApiException;
import rw.lexora.identity.security.Hashing;

/**
 * A personal calendar feed (.ics) that a phone or Outlook can subscribe to. The link carries a long random secret; only its
 * hash is stored. The feed holds what the person already sees on their own calendar: events they created, attend, or that
 * belong to a matter they work on, plus their open tasks that have a due date. Titles and places only, no descriptions.
 */
@Service
@Transactional
public class CalendarFeedService {
    public record Status(boolean active, Instant createdAt, Instant lastUsedAt) {}

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final JdbcTemplate jdbc;
    private final AuditService audit;

    public CalendarFeedService(JdbcTemplate jdbc, AuditService audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public Status status(UUID userId) {
        return jdbc.query("select created_at, last_used_at from calendar_feed_tokens where user_id = ?",
                rs -> rs.next() ? new Status(true, rs.getTimestamp(1).toInstant(), rs.getTimestamp(2) == null ? null : rs.getTimestamp(2).toInstant())
                        : new Status(false, null, null), userId);
    }

    /** Makes a new secret, replacing any earlier one, and returns it. It is shown once and cannot be read back. */
    public String create(UUID userId) {
        String token = Hashing.randomToken();
        jdbc.update("""
                insert into calendar_feed_tokens (user_id, token_hash) values (?, ?)
                on conflict (user_id) do update set token_hash = excluded.token_hash, created_at = now(), last_used_at = null
                """, userId, Hashing.sha256Hex(token));
        audit.record("CALENDAR_FEED_CREATED", "USER", userId.toString(), Map.of());
        return token;
    }

    public void revoke(UUID userId) {
        if (jdbc.update("delete from calendar_feed_tokens where user_id = ?", userId) > 0) {
            audit.record("CALENDAR_FEED_REVOKED", "USER", userId.toString(), Map.of());
        }
    }

    /** The calendar for the secret in a link. An unknown secret, or a person who is no longer active, is simply not found. */
    public byte[] feed(String token) {
        if (token == null || token.length() < 20) throw notFound();
        List<UUID> who = jdbc.query("""
                select f.user_id from calendar_feed_tokens f join users u on u.id = f.user_id
                where f.token_hash = ? and u.status = 'ACTIVE'
                """, (rs, i) -> rs.getObject(1, UUID.class), Hashing.sha256Hex(token));
        if (who.isEmpty()) throw notFound();
        UUID me = who.get(0);
        jdbc.update("update calendar_feed_tokens set last_used_at = now() where user_id = ?", me);

        StringBuilder b = new StringBuilder();
        line(b, "BEGIN:VCALENDAR");
        line(b, "VERSION:2.0");
        line(b, "PRODID:-//Lexora//Staff calendar//EN");
        line(b, "CALSCALE:GREGORIAN");
        line(b, "X-WR-CALNAME:Lexora");
        Instant now = Instant.now();
        jdbc.query("""
                select e.id, e.event_type, e.title, e.starts_at, e.ends_at, coalesce(e.court, e.location), m.reference
                from calendar_events e left join matters m on m.id = e.matter_id
                where e.status = 'SCHEDULED' and e.starts_at >= ? and e.starts_at < ?
                  and (e.created_by = ?
                       or exists (select 1 from calendar_event_attendees a where a.event_id = e.id and a.user_id = ?)
                       or (e.matter_id is not null and exists (select 1 from matter_assignments x where x.matter_id = e.matter_id and x.user_id = ?)))
                order by e.starts_at limit 1000
                """, rs -> {
            Instant start = rs.getTimestamp(4).toInstant();
            Timestamp endTs = rs.getTimestamp(5);
            Instant end = endTs == null ? start.plusSeconds(3600) : endTs.toInstant();
            String kind = rs.getString(2).substring(0, 1) + rs.getString(2).substring(1).toLowerCase();
            String ref = rs.getString(7);
            line(b, "BEGIN:VEVENT");
            line(b, "UID:event-" + rs.getObject(1, UUID.class) + "@lexora");
            line(b, "DTSTAMP:" + STAMP.format(now));
            line(b, "DTSTART:" + STAMP.format(start));
            line(b, "DTEND:" + STAMP.format(end));
            line(b, "SUMMARY:" + escape(kind + ": " + rs.getString(3)));
            if (rs.getString(6) != null && !rs.getString(6).isBlank()) line(b, "LOCATION:" + escape(rs.getString(6)));
            if (ref != null) line(b, "DESCRIPTION:" + escape("Matter " + ref));
            line(b, "END:VEVENT");
        }, Timestamp.from(now.minusSeconds(30L * 86400)), Timestamp.from(now.plusSeconds(366L * 86400)), me, me, me);
        jdbc.query("""
                select t.id, t.title, t.due_date, m.reference from tasks t left join matters m on m.id = t.matter_id
                where t.assignee_id = ? and t.status in ('OPEN','IN_PROGRESS') and t.due_date is not null
                  and t.due_date >= current_date - 30 and t.due_date < current_date + 366
                order by t.due_date limit 1000
                """, rs -> {
            LocalDate d = rs.getDate(3).toLocalDate();
            line(b, "BEGIN:VEVENT");
            line(b, "UID:task-" + rs.getObject(1, UUID.class) + "@lexora");
            line(b, "DTSTAMP:" + STAMP.format(now));
            line(b, "DTSTART;VALUE=DATE:" + DAY.format(d));
            line(b, "DTEND;VALUE=DATE:" + DAY.format(d.plusDays(1)));
            line(b, "SUMMARY:" + escape("Task due: " + rs.getString(2)));
            if (rs.getString(4) != null) line(b, "DESCRIPTION:" + escape("Matter " + rs.getString(4)));
            line(b, "TRANSP:TRANSPARENT");
            line(b, "END:VEVENT");
        }, me);
        line(b, "END:VCALENDAR");
        return b.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static ApiException notFound() { return ApiException.notFound("Calendar"); }

    private static void line(StringBuilder b, String s) { b.append(s).append("\r\n"); }

    /** Text values may not carry commas, semicolons, backslashes or line breaks unescaped (RFC 5545). */
    static String escape(String s) {
        return s.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace("\r", "").replace("\n", "\\n");
    }
}
