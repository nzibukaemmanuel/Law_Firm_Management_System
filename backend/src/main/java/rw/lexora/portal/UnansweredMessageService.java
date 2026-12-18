package rw.lexora.portal;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.notification.NotificationService;

/**
 * A client who writes and hears nothing for two days loses trust in the firm. When a client message has had no staff reply in
 * that thread since, the lead lawyer of its matter (or, for a general message, of the client's open matters) is told once.
 * Only the last 30 days are looked at, so switching this on does not raise old conversations. The notification carries no
 * message text.
 */
@Service
public class UnansweredMessageService {
    private static final Logger log = LoggerFactory.getLogger(UnansweredMessageService.class);
    private final JdbcTemplate jdbc;
    private final NotificationService notifications;

    public UnansweredMessageService(JdbcTemplate jdbc, NotificationService notifications) {
        this.jdbc = jdbc;
        this.notifications = notifications;
    }

    @Scheduled(initialDelayString = "PT6M", fixedDelayString = "PT30M")
    public void scheduled() {
        try {
            runOnce();
        } catch (RuntimeException e) {
            log.warn("Unanswered message check failed: {}", e.getMessage());
        }
    }

    /** Returns the number of notifications created. */
    @Transactional
    public int runOnce() {
        record Waiting(UUID id, UUID clientId, UUID matterId) {}
        List<Waiting> waiting = jdbc.query("""
                select m.id, m.client_id, m.matter_id from messages m
                where m.sender_kind = 'CLIENT' and m.unanswered_alerted_at is null
                  and m.created_at < now() - interval '2 days' and m.created_at > now() - interval '30 days'
                  and not exists (select 1 from messages r where r.client_id = m.client_id and r.sender_kind = 'STAFF'
                                  and r.created_at > m.created_at)
                """, (rs, i) -> new Waiting(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class)));
        int count = 0;
        for (Waiting w : waiting) {
            Set<UUID> who = new LinkedHashSet<>(jdbc.query("""
                    select distinct a.user_id from matter_assignments a join matters x on x.id = a.matter_id join users u on u.id = a.user_id
                    where a.role = 'LEAD' and u.status = 'ACTIVE'
                      and (a.matter_id = ? or (?::uuid is null and x.client_id = ? and x.status not in ('CLOSED','ARCHIVED')))
                    """, (rs, i) -> rs.getObject(1, UUID.class), w.matterId(), w.matterId(), w.clientId()));
            for (UUID u : who) {
                notifications.create(u, "CLIENT_MESSAGE_WAITING", "A client message has waited two days for a reply", "/clients/" + w.clientId());
                count++;
            }
            jdbc.update("update messages set unanswered_alerted_at = now() where id = ?", w.id());
        }
        return count;
    }
}
