package rw.lexora.notification;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.identity.security.CurrentUser;

/**
 * In-app notifications. Text is kept generic on purpose: no privileged or client-confidential detail is stored
 * in a notification or sent by email; the recipient opens the linked record, where access rules apply.
 */
@Service
@Transactional
public class NotificationService {
    public record Item(UUID id, String kind, String title, String link, boolean read, Instant createdAt) {}

    public record Inbox(long unread, List<Item> items) {}

    private final JdbcTemplate jdbc;
    private final rw.lexora.portal.ClientAlertService alerts;

    public NotificationService(JdbcTemplate jdbc, @org.springframework.context.annotation.Lazy rw.lexora.portal.ClientAlertService alerts) {
        this.jdbc = jdbc;
        this.alerts = alerts;
    }

    /** Creates a notification for someone else; never notifies the person who caused it. */
    public void notifyUser(UUID userId, String kind, String title, String link) {
        if (userId == null) return;
        var me = CurrentUser.get();
        if (me.isPresent() && me.get().id().equals(userId)) return;
        create(userId, kind, title, link);
    }

    /** Creates a notification unconditionally (used by scheduled reminders). */
    public void create(UUID userId, String kind, String title, String link) {
        jdbc.update("insert into notifications (user_id, kind, title, link) values (?, ?, ?, ?)",
                userId, kind, title, link);
        alerts.onNotification(userId, kind); // a portal client also gets a short, generic email if they want one
    }

    @Transactional(readOnly = true)
    public Inbox inbox(boolean unreadOnly) {
        UUID me = CurrentUser.require().id();
        long unread = jdbc.queryForObject(
                "select count(*) from notifications where user_id = ? and read_at is null", Long.class, me);
        List<Item> items = jdbc.query("""
                select id, kind, title, link, read_at is not null as is_read, created_at
                from notifications where user_id = ? and (? = false or read_at is null)
                order by created_at desc limit 50
                """, (rs, i) -> new Item(rs.getObject("id", UUID.class), rs.getString("kind"),
                rs.getString("title"), rs.getString("link"), rs.getBoolean("is_read"),
                rs.getTimestamp("created_at").toInstant()), me, unreadOnly);
        return new Inbox(unread, items);
    }

    /** Only the owner's own notification can be marked; anything else is silently a no-op (no disclosure). */
    public void markRead(UUID id) {
        jdbc.update("update notifications set read_at = now() where id = ? and user_id = ? and read_at is null",
                id, CurrentUser.require().id());
    }

    public void markAllRead() {
        jdbc.update("update notifications set read_at = now() where user_id = ? and read_at is null",
                CurrentUser.require().id());
    }
}
