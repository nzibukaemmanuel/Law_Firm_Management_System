package rw.lexora.portal;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Text reminders to portal clients for a hearing in the next 24 hours, an invoice due within 3 days and an invoice that
 * is overdue (up to 14 days). Each is sent once per person. They follow the same rules as every client text: the firm
 * switched texts on, the phone is confirmed, the client chose the group (appointments or invoices), daytime only,
 * daily caps. A reminder that cannot go out yet (night, cap) is tried again on the next run. No names, dates or amounts.
 */
@Service
public class ClientReminderService {
    private static final Logger log = LoggerFactory.getLogger(ClientReminderService.class);

    /**
     * An invoice the client still has to pay: open, with something left after payments, credits, withheld tax and refunds,
     * and no payment report from the client waiting for the firm (they have already told us they paid).
     */
    private static final String STILL_OWED = "i.status in ('ISSUED', 'PARTIALLY_PAID') and i.balance > 0"
            + " and not exists (select 1 from payment_claims pc where pc.invoice_id = i.id and pc.status = 'WAITING')";

    private final JdbcTemplate jdbc;
    private final ClientSmsService sms;

    public ClientReminderService(JdbcTemplate jdbc, ClientSmsService sms) {
        this.jdbc = jdbc;
        this.sms = sms;
    }

    @Scheduled(initialDelayString = "PT3M", fixedDelayString = "PT15M")
    public void scheduled() {
        try {
            runOnce();
        } catch (RuntimeException e) {
            log.warn("Client reminders failed: {}", e.toString());
        }
    }

    /** Returns how many reminders were handled (sent, failed or skipped because the client opted out). */
    public int runOnce() {
        if (!sms.isEnabled() || !sms.withinHours()) return 0;
        LocalDate today = sms.today();
        int n = 0;
        List<UUID[]> hearings = jdbc.query("""
                select e.id, cu.user_id from calendar_events e
                  join client_users cu on cu.client_id = coalesce(e.client_id, (select m.client_id from matters m where m.id = e.matter_id))
                 where e.event_type = 'HEARING' and e.status = 'SCHEDULED'
                   and e.starts_at > now() and e.starts_at <= now() + interval '24 hours'
                   and not exists (select 1 from client_reminders r where r.kind = 'HEARING' and r.ref_id = e.id and r.user_id = cu.user_id)
                """, (rs, i) -> new UUID[] {rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)});
        for (UUID[] h : hearings) n += send("HEARING", "APPOINTMENTS", h[0], h[1]);
        n += invoices("DUE_SOON", "i.due_date between ? and ?", today, today.plusDays(3));
        n += invoices("OVERDUE", "i.due_date between ? and ?", today.minusDays(14), today.minusDays(1));
        return n;
    }

    private int invoices(String kind, String dateRule, LocalDate from, LocalDate to) {
        List<UUID[]> rows = jdbc.query("select i.id, cu.user_id from invoices i join client_users cu on cu.client_id = i.client_id where "
                + STILL_OWED + " and " + dateRule + """

                   and not exists (select 1 from client_reminders r where r.kind = ? and r.ref_id = i.id and r.user_id = cu.user_id)
                """, (rs, i) -> new UUID[] {rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)},
                java.sql.Date.valueOf(from), java.sql.Date.valueOf(to), kind);
        int n = 0;
        for (UUID[] r : rows) n += send(kind, "INVOICES", r[0], r[1]);
        if (n > 0) log.info("Client invoice reminders {} handled: {}", kind, n);
        return n;
    }

    private int send(String kind, String group, UUID ref, UUID userId) {
        if (!sms.remind(userId, group, kind)) return 0; // not possible right now: try again next run
        jdbc.update("insert into client_reminders (kind, ref_id, user_id) values (?, ?, ?) on conflict do nothing", kind, ref, userId);
        return 1;
    }
}
