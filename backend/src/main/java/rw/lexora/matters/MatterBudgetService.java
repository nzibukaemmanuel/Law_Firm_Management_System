package rw.lexora.matters;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.audit.AuditService;
import rw.lexora.common.api.ApiException;
import rw.lexora.notification.NotificationService;

/**
 * A fee budget for a matter. "Used" is what has been invoiced (issued, part-paid or paid invoices) plus billable time and
 * expenses not yet on an invoice. Nothing is blocked: the lead lawyer and the managing partners are told once at 80% and
 * once at 100%, so the client can be warned before the work outgrows what was agreed.
 */
@Service
@Transactional
public class MatterBudgetService {
    public record Status(Long budget, long invoiced, long unbilled, long used, int percent, String level) {}

    private final JdbcTemplate jdbc;
    private final MatterAccessService access;
    private final AuditService audit;
    private final NotificationService notifications;

    public MatterBudgetService(JdbcTemplate jdbc, MatterAccessService access, AuditService audit, NotificationService notifications) {
        this.jdbc = jdbc;
        this.access = access;
        this.audit = audit;
        this.notifications = notifications;
    }

    @Transactional(readOnly = true)
    public Status status(UUID matterId) {
        access.requireReadable(matterId);
        return compute(matterId);
    }

    /** Sets or, with null, removes the budget. A raised budget lets the 80% and 100% notices fire again if reached again. */
    public Status set(UUID matterId, Long amount) {
        access.requireWritable(matterId);
        if (amount != null && amount <= 0) throw ApiException.badRequest("VALIDATION_FAILED", "The budget must be more than zero");
        jdbc.update("update matters set fee_budget = ? where id = ?", amount, matterId);
        Status s = compute(matterId);
        jdbc.update("delete from matter_budget_alerts where matter_id = ? and level > ?", matterId, s.percent());
        audit.record("MATTER_BUDGET_SET", "MATTER", matterId.toString(), Map.of("budget", amount == null ? "none" : amount.toString()));
        return s;
    }

    @Scheduled(initialDelayString = "PT3M", fixedDelayString = "PT1H")
    public void scheduled() {
        runOnce();
    }

    /** Tells the right people about matters that have newly reached 80% or 100%. Returns the number of notices created. */
    public int runOnce() {
        List<UUID> open = jdbc.query("select id from matters where fee_budget is not null and status not in ('CLOSED','ARCHIVED')",
                (rs, i) -> rs.getObject(1, UUID.class));
        int count = 0;
        for (UUID id : open) {
            Status s = compute(id);
            for (int level : new int[] {80, 100}) {
                if (s.percent() < level) continue;
                int fresh = jdbc.update("insert into matter_budget_alerts (matter_id, level) values (?, ?) on conflict do nothing", id, level);
                if (fresh == 0) continue;
                String ref = jdbc.queryForObject("select reference from matters where id = ?", String.class, id);
                String title = level == 100 ? "Matter " + ref + " has used its whole fee budget" : "Matter " + ref + " has used 80% of its fee budget";
                for (UUID u : recipients(id)) {
                    notifications.notifyUser(u, "MATTER_BUDGET", title, "/matters/" + id);
                    count++;
                }
            }
        }
        return count;
    }

    private Status compute(UUID matterId) {
        Long budget = jdbc.queryForObject("select fee_budget from matters where id = ?", Long.class, matterId);
        long invoiced = jdbc.queryForObject("select coalesce(sum(total), 0) from invoices where matter_id = ? and status in ('ISSUED','PARTIALLY_PAID','PAID')", Long.class, matterId);
        long unbilled = jdbc.queryForObject("""
                select coalesce((select sum(round(hours * hourly_rate)) from time_entries where matter_id = ? and billable and invoice_id is null), 0)
                     + coalesce((select sum(amount) from expenses where matter_id = ? and billable and invoice_id is null), 0)
                """, Long.class, matterId, matterId);
        long used = invoiced + unbilled;
        int percent = budget == null ? 0 : (int) Math.min(9999, used * 100 / budget);
        String level = budget == null ? "NONE" : percent >= 100 ? "OVER" : percent >= 80 ? "WATCH" : "OK";
        return new Status(budget, invoiced, unbilled, used, percent, level);
    }

    private List<UUID> recipients(UUID matterId) {
        return jdbc.query("""
                select a.user_id from matter_assignments a where a.matter_id = ? and a.role = 'LEAD'
                union
                select distinct u.id from users u join user_roles ur on ur.user_id = u.id join roles r on r.id = ur.role_id
                where r.code = 'MANAGING_PARTNER' and u.status = 'ACTIVE'
                """, (rs, i) -> rs.getObject(1, UUID.class), matterId);
    }
}
