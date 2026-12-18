package rw.lexora.portal;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.common.api.ApiException;

/**
 * An iCalendar file for one hearing or appointment of the client, so they can put it in their own phone calendar.
 * The summary is fixed wording: the event's own title and notes are internal and never leave the firm.
 */
@Service
public class PortalCalendarService {
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);
    private final JdbcTemplate jdbc;

    public PortalCalendarService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public byte[] ics(UUID eventId, UUID clientId) {
        var rows = jdbc.query("""
                select e.event_type, e.starts_at, e.ends_at, e.court, e.location, m.reference
                from calendar_events e left join matters m on m.id = e.matter_id
                where e.id = ? and e.status = 'SCHEDULED' and e.event_type in ('HEARING','APPOINTMENT','MEETING')
                  and coalesce(e.client_id, m.client_id) = ?
                """, (rs, i) -> new Object[] {rs.getString(1), rs.getTimestamp(2).toInstant(),
                rs.getTimestamp(3) == null ? null : rs.getTimestamp(3).toInstant(), rs.getString(4), rs.getString(5), rs.getString(6)},
                eventId, clientId);
        if (rows.isEmpty()) throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Event not found");
        Object[] r = rows.get(0);
        boolean hearing = "HEARING".equals(r[0]);
        Instant start = (Instant) r[1];
        Instant end = r[2] == null ? start.plusSeconds(3600) : (Instant) r[2];
        String where = hearing ? (String) r[3] : (String) r[4];
        StringBuilder b = new StringBuilder();
        line(b, "BEGIN:VCALENDAR");
        line(b, "VERSION:2.0");
        line(b, "PRODID:-//Lexora//Client portal//EN");
        line(b, "CALSCALE:GREGORIAN");
        line(b, "BEGIN:VEVENT");
        line(b, "UID:" + eventId + "@lexora");
        line(b, "DTSTAMP:" + STAMP.format(Instant.now()));
        line(b, "DTSTART:" + STAMP.format(start));
        line(b, "DTEND:" + STAMP.format(end));
        line(b, "SUMMARY:" + escape(hearing ? "Court hearing" : "Appointment with the firm"));
        if (where != null && !where.isBlank()) line(b, "LOCATION:" + escape(where));
        if (r[5] != null) line(b, "DESCRIPTION:" + escape("Matter " + r[5]));
        line(b, "END:VEVENT");
        line(b, "END:VCALENDAR");
        return b.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static void line(StringBuilder b, String s) { b.append(s).append("\r\n"); }

    /** Text values may not carry commas, semicolons, backslashes or line breaks unescaped (RFC 5545). */
    static String escape(String s) {
        return s.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace("\r", "").replace("\n", "\\n");
    }
}
