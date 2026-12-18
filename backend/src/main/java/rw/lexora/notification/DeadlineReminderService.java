package rw.lexora.notification;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Hearings and deadlines are the costliest things to miss, so they are reminded in steps: 7 days, 3 days and 24 hours ahead.
 * Everyone who works on the matter is told (the person who set it, the attendees and the matter team). Only the last step
 * also sends an SMS, to keep the SMS budget for what is urgent. A run sends at most one reminder per event, the latest
 * step that is due, so an event created two days ahead is not told about a step that has already passed.
 */
@Service
public class DeadlineReminderService {
    private static final String BODY = "You have an upcoming item in Lexora. Sign in to view the details.";

    private final JdbcTemplate jdbc;
    private final NotificationService notifications;
    private final MessageSender sender;
    private final SmsSender sms;

    public DeadlineReminderService(JdbcTemplate jdbc, NotificationService notifications, MessageSender sender, SmsSender sms) {
        this.jdbc = jdbc;
        this.notifications = notifications;
        this.sender = sender;
        this.sms = sms;
    }

    /** Returns the number of notifications created. */
    public int runOnce() {
        return stagedReminders() + missedEvents() + overdueTasks();
    }

    private static String when(int stage) {
        return switch (stage) { case 1 -> "within 7 days"; case 2 -> "within 3 days"; default -> "within 24 hours"; };
    }

    private int stagedReminders() {
        record Due(UUID id, String type, String title, int stage) {}
        List<Due> due = jdbc.query("""
                select id, event_type, title, due_stage from (
                    select id, event_type, title, reminder_stage,
                           case when starts_at <= now() + interval '1 day' then 3
                                when starts_at <= now() + interval '3 days' then 2 else 1 end as due_stage
                    from calendar_events
                    where event_type in ('HEARING','DEADLINE') and status = 'SCHEDULED'
                      and starts_at > now() and starts_at <= now() + interval '7 days') e
                where reminder_stage < due_stage
                """, (rs, i) -> new Due(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getInt(4)));
        int count = 0;
        for (Due d : due) {
            String label = d.type().substring(0, 1) + d.type().substring(1).toLowerCase();
            for (UUID u : team(d.id())) {
                tell(u, "EVENT_REMINDER", label + " " + when(d.stage()) + ": " + d.title(), "/calendar", d.stage() == 3);
                count++;
            }
            jdbc.update("update calendar_events set reminder_stage = ?, reminder_sent_at = now() where id = ?", d.stage(), d.id());
        }
        return count;
    }

    /**
     * A hearing or deadline that passed two hours ago and is still SCHEDULED was neither completed nor cancelled. The team and
     * every managing partner are told once. Only the last 30 days are looked at, so switching this on does not flood old records.
     */
    private int missedEvents() {
        record Missed(UUID id, String type, String title) {}
        List<Missed> missed = jdbc.query("""
                select id, event_type, title from calendar_events
                where event_type in ('HEARING','DEADLINE') and status = 'SCHEDULED' and missed_alerted_at is null
                  and starts_at < now() - interval '2 hours' and starts_at > now() - interval '30 days'
                """, (rs, i) -> new Missed(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3)));
        int count = 0;
        for (Missed m : missed) {
            Set<UUID> who = team(m.id());
            who.addAll(managingPartners());
            String label = m.type().substring(0, 1) + m.type().substring(1).toLowerCase();
            for (UUID u : who) {
                tell(u, "EVENT_MISSED", label + " passed and was not marked completed or cancelled: " + m.title(), "/calendar", false);
                count++;
            }
            jdbc.update("update calendar_events set missed_alerted_at = now() where id = ?", m.id());
        }
        return count;
    }

    /**
     * An open task two or more days past its due date is told again, to the matter's lead lawyer and the person who set it
     * (the assignee was already told when it fell due). Once per due date, and only the last 30 days are looked at.
     */
    private int overdueTasks() {
        record Late(UUID id, String title, UUID assignee, UUID creator, UUID lead) {}
        List<Late> late = jdbc.query("""
                select t.id, t.title, t.assignee_id, t.created_by,
                       (select a.user_id from matter_assignments a where a.matter_id = t.matter_id and a.role = 'LEAD')
                from tasks t
                where t.status in ('OPEN','IN_PROGRESS') and t.escalated_at is null and t.due_date is not null
                  and t.due_date <= current_date - 2 and t.due_date > current_date - 30
                """, (rs, i) -> new Late(rs.getObject(1, UUID.class), rs.getString(2), rs.getObject(3, UUID.class),
                rs.getObject(4, UUID.class), rs.getObject(5, UUID.class)));
        int count = 0;
        for (Late t : late) {
            Set<UUID> who = new LinkedHashSet<>();
            who.add(t.creator());
            if (t.lead() != null) who.add(t.lead());
            who.remove(t.assignee());
            for (UUID u : who) {
                notifications.create(u, "TASK_OVERDUE", "A task is two or more days overdue: " + t.title(), "/tasks");
                count++;
            }
            jdbc.update("update tasks set escalated_at = now() where id = ?", t.id());
        }
        return count;
    }

    private List<UUID> managingPartners() {
        return jdbc.query("""
                select distinct u.id from users u join user_roles ur on ur.user_id = u.id join roles r on r.id = ur.role_id
                where r.code = 'MANAGING_PARTNER' and u.status = 'ACTIVE'
                """, (rs, i) -> rs.getObject(1, UUID.class));
    }

    /** Whoever set the event, the attendees, and everyone assigned to the matter, once each. */
    private Set<UUID> team(UUID eventId) {
        return new LinkedHashSet<>(jdbc.query("""
                select u.id from users u where u.status = 'ACTIVE' and u.id in (
                    select created_by from calendar_events where id = ?
                    union select user_id from calendar_event_attendees where event_id = ?
                    union select a.user_id from matter_assignments a join calendar_events e on e.matter_id = a.matter_id where e.id = ?)
                """, (rs, i) -> rs.getObject(1, UUID.class), eventId, eventId, eventId));
    }

    private void tell(UUID userId, String kind, String title, String link, boolean withSms) {
        notifications.create(userId, kind, title, link);
        jdbc.query("select email, phone from users where id = ? and status = 'ACTIVE'", rs -> {
            sender.send(rs.getString(1), "Lexora reminder", BODY);
            if (withSms && rs.getString(2) != null) sms.send(rs.getString(2), "Lexora: you have an upcoming item. Sign in to view it.");
        }, userId);
    }
}
