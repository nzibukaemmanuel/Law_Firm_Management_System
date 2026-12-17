package rw.lexora.notification;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * A short morning summary for each staff member: today's events and hearings, tasks due today and overdue tasks.
 * Counts only, never titles, names or matters. Sent once per working day (Monday to Friday) after 07:30 Kigali time,
 * and only when there is something to say. Email is on by default; a text to the person's own phone is opt-in.
 */
@Service
public class StaffDigestService {
    private static final Logger log = LoggerFactory.getLogger(StaffDigestService.class);
    static final ZoneId KIGALI = ZoneId.of("Africa/Kigali");
    static final LocalTime FROM = LocalTime.of(7, 30);
    static final LocalTime UNTIL = LocalTime.of(12, 0);

    public record Prefs(boolean email, boolean sms, boolean hasPhone) {}

    private record Counts(int events, int hearings, int due, int overdue) {
        boolean empty() { return events + due + overdue == 0; }
    }

    private final JdbcTemplate jdbc;
    private final MessageSender mail;
    private final SmsSender sms;
    private final boolean enabled;
    private final String url;
    private volatile Clock clock = Clock.system(KIGALI);

    public StaffDigestService(JdbcTemplate jdbc, MessageSender mail, SmsSender sms,
                              @Value("${lexora.digest.enabled:true}") boolean enabled,
                              @Value("${lexora.frontend-url:}") String frontendUrl) {
        this.jdbc = jdbc;
        this.mail = mail;
        this.sms = sms;
        this.enabled = enabled;
        this.url = frontendUrl.replaceAll("/+$", "");
    }

    /** For tests only: the service is proxied, so the clock is set through a method. */
    public void useClock(Clock c) { this.clock = c; }

    @Scheduled(initialDelayString = "PT4M", fixedDelayString = "PT15M")
    public void scheduled() {
        try {
            runOnce();
        } catch (RuntimeException e) {
            log.warn("Staff digest failed: {}", e.toString());
        }
    }

    /** Returns how many people were sent a summary. */
    @Transactional
    public int runOnce() {
        if (!enabled) return 0;
        LocalDate today = LocalDate.now(clock);
        LocalTime now = LocalTime.now(clock);
        if (today.getDayOfWeek() == DayOfWeek.SATURDAY || today.getDayOfWeek() == DayOfWeek.SUNDAY || now.isBefore(FROM) || !now.isBefore(UNTIL)) return 0;
        record Who(UUID id, String email, String phone, boolean wantsEmail, boolean wantsSms) {}
        List<Who> people = jdbc.query("""
                select u.id, u.email, u.phone, coalesce(p.email, true), coalesce(p.sms, false)
                  from users u left join staff_digest_prefs p on p.user_id = u.id
                 where u.status = 'ACTIVE' and not exists (select 1 from client_users cu where cu.user_id = u.id)
                   and (p.last_sent_on is null or p.last_sent_on < ?)
                """, (rs, i) -> new Who(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getBoolean(4), rs.getBoolean(5)),
                java.sql.Date.valueOf(today));
        int sent = 0;
        for (Who w : people) {
            Counts c = counts(w.id(), today);
            if (!c.empty() && (w.wantsEmail() || w.wantsSms())) {
                try {
                    if (w.wantsEmail()) mail.send(w.email(), "LEXORA: your day", emailText(c));
                    if (w.wantsSms() && w.phone() != null) PhoneNumbers.toE164(w.phone()).ifPresent(p -> sms.send(p, smsText(c)));
                    sent++;
                } catch (RuntimeException e) {
                    log.warn("A staff summary was not sent: {}", e.toString());
                }
            }
            jdbc.update("""
                    insert into staff_digest_prefs (user_id, last_sent_on) values (?, ?)
                    on conflict (user_id) do update set last_sent_on = excluded.last_sent_on
                    """, w.id(), java.sql.Date.valueOf(today));
        }
        return sent;
    }

    private Counts counts(UUID id, LocalDate today) {
        java.sql.Date d = java.sql.Date.valueOf(today);
        int[] ev = jdbc.query("""
                select count(distinct e.id), count(distinct e.id) filter (where e.event_type = 'HEARING')
                  from calendar_events e left join calendar_event_attendees a on a.event_id = e.id
                 where e.status = 'SCHEDULED' and (e.created_by = ? or a.user_id = ?)
                   and (e.starts_at at time zone 'Africa/Kigali')::date = ?
                """, rs -> { rs.next(); return new int[] {rs.getInt(1), rs.getInt(2)}; }, id, id, d);
        int[] tk = jdbc.query("""
                select count(*) filter (where due_date = ?), count(*) filter (where due_date < ?) from tasks
                 where assignee_id = ? and status in ('OPEN', 'IN_PROGRESS') and due_date is not null
                """, rs -> { rs.next(); return new int[] {rs.getInt(1), rs.getInt(2)}; }, d, d, id);
        return new Counts(ev[0], ev[1], tk[0], tk[1]);
    }

    String summary(Counts c) {
        java.util.List<String> parts = new java.util.ArrayList<>();
        if (c.events > 0) parts.add(c.events + (c.events == 1 ? " event" : " events") + (c.hearings > 0 ? " (" + c.hearings + (c.hearings == 1 ? " hearing" : " hearings") + ")" : ""));
        if (c.due > 0) parts.add(c.due + (c.due == 1 ? " task due today" : " tasks due today"));
        if (c.overdue > 0) parts.add(c.overdue + (c.overdue == 1 ? " overdue task" : " overdue tasks"));
        return String.join(", ", parts);
    }

    private String emailText(Counts c) {
        return "Good morning. Today you have " + summary(c) + ".\n\nSign in to see them: " + url + "/calendar\n\n"
                + "You can turn this summary off or get it as a text under Account & security.\n\nLEXORA";
    }

    private String smsText(Counts c) { return "LEXORA: today " + summary(c) + ". Sign in for details."; }

    // ---- the person's own setting ---------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public Prefs prefs(UUID userId) {
        boolean phone = Boolean.TRUE.equals(jdbc.queryForObject("select coalesce(phone, '') <> '' from users where id = ?", Boolean.class, userId));
        return jdbc.query("select email, sms from staff_digest_prefs where user_id = ?", (rs, i) -> new Prefs(rs.getBoolean(1), rs.getBoolean(2), phone), userId)
                .stream().findFirst().orElse(new Prefs(true, false, phone));
    }

    @Transactional
    public Prefs save(UUID userId, boolean email, boolean smsOn) {
        Prefs now = prefs(userId);
        if (smsOn && !now.hasPhone()) throw rw.lexora.common.api.ApiException.badRequest("NO_PHONE", "Add your phone number to your profile first");
        jdbc.update("""
                insert into staff_digest_prefs (user_id, email, sms, updated_at) values (?, ?, ?, now())
                on conflict (user_id) do update set email = excluded.email, sms = excluded.sms, updated_at = now()
                """, userId, email, smsOn);
        return prefs(userId);
    }
}
