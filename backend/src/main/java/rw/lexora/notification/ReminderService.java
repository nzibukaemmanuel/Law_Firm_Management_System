package rw.lexora.notification;

import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.matters.MatterService;

/**
 * Creates reminders once per item: events starting within 24 hours (for the creator and attendees) and open tasks
 * due by tomorrow or already overdue (for the assignee). The email carries no case detail; the in-app
 * notification links to the record, where access rules apply. Re-scheduling or changing a due date resets the flag.
 */
@Service
public class ReminderService {
    private static final Logger log = LoggerFactory.getLogger(ReminderService.class);
    private static final String SMS_TEXT = "Lexora: you have an upcoming item. Sign in to view it.";
    private static final String BODY = "You have an upcoming item in Lexora. Sign in to view the details.";

    private final JdbcTemplate jdbc;
    private final NotificationService notifications;
    private final MessageSender sender;
    private final SmsSender sms;
    private final DeadlineReminderService deadlines;

    public ReminderService(JdbcTemplate jdbc, NotificationService notifications, MessageSender sender,
                           SmsSender sms, DeadlineReminderService deadlines) {
        this.deadlines = deadlines;
        this.jdbc = jdbc;
        this.notifications = notifications;
        this.sender = sender;
        this.sms = sms;
    }

    @Scheduled(initialDelayString = "PT1M", fixedDelayString = "PT15M")
    public void scheduled() {
        try {
            runOnce();
        } catch (RuntimeException e) {
            log.warn("Reminder run failed: {}", e.getMessage());
        }
    }

    /** Returns the number of reminders created. */
    @Transactional
    public int runOnce() {
        int count = deadlines.runOnce();
        List<UUID> events = jdbc.query("""
                select id from calendar_events where status = 'SCHEDULED' and reminder_sent_at is null
                  and event_type not in ('HEARING','DEADLINE') -- those have stepped reminders (DeadlineReminderService)
                  and starts_at > now() and starts_at <= now() + interval '24 hours'
                """, (rs, i) -> rs.getObject(1, UUID.class));
        for (UUID id : events) {
            List<UUID> people = jdbc.query("""
                    select created_by from calendar_events where id = ?
                    union select user_id from calendar_event_attendees where event_id = ?
                    """, (rs, i) -> rs.getObject(1, UUID.class), id, id);
            for (UUID u : people) {
                remind(u, "EVENT_REMINDER", "Reminder: an event starts within 24 hours", "/calendar");
                count++;
            }
            jdbc.update("update calendar_events set reminder_sent_at = now() where id = ?", id);
        }
        LocalDate tomorrow = LocalDate.now(MatterService.FIRM_ZONE).plusDays(1);
        List<UUID[]> tasks = jdbc.query("""
                select id, assignee_id from tasks where status in ('OPEN','IN_PROGRESS') and reminder_sent_at is null
                  and due_date is not null and due_date <= ?
                """, (rs, i) -> new UUID[] {rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)},
                Date.valueOf(tomorrow));
        for (UUID[] t : tasks) {
            remind(t[1], "TASK_DUE", "A task is due soon or overdue", "/tasks");
            jdbc.update("update tasks set reminder_sent_at = now() where id = ?", t[0]);
            count++;
        }
        return count;
    }

    private void remind(UUID userId, String kind, String title, String link) {
        notifications.create(userId, kind, title, link);
        jdbc.query("select email, phone from users where id = ? and status = 'ACTIVE'", rs -> {
            sender.send(rs.getString(1), "Lexora reminder", BODY);
            if (rs.getString(2) != null) sms.send(rs.getString(2), SMS_TEXT);
        }, userId);
    }
}
