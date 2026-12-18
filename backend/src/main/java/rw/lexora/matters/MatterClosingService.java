package rw.lexora.matters;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * What is still open on a matter before it is closed: tasks, hearings and deadlines ahead, work not yet billed,
 * unpaid invoices and money held in trust for the client. The check is advice; closing with open items needs the
 * person to confirm they have seen them. Used by MatterService, inside its transaction.
 */
public class MatterClosingService {
    public record Item(String code, String label, long count, long amount) {}

    public record ClosingCheck(List<Item> items, boolean ready) {}

    private final JdbcTemplate jdbc;

    MatterClosingService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public ClosingCheck check(UUID matterId) {
        List<Item> found = new ArrayList<>();
        add(found, "OPEN_TASKS", "Tasks not done", one("select count(*), 0 from tasks where matter_id = ? and status in ('OPEN','IN_PROGRESS')", matterId));
        add(found, "UPCOMING_EVENTS", "Hearings, deadlines or meetings still ahead",
                one("select count(*), 0 from calendar_events where matter_id = ? and status = 'SCHEDULED' and starts_at > now()", matterId));
        add(found, "UNBILLED_TIME", "Billable time not yet on an invoice (RWF)",
                one("select count(*), coalesce(sum(round(hours * hourly_rate)), 0)::bigint from time_entries where matter_id = ? and billable and invoice_id is null", matterId));
        add(found, "UNBILLED_EXPENSES", "Billable expenses not yet on an invoice (RWF)",
                one("select count(*), coalesce(sum(amount), 0) from expenses where matter_id = ? and billable and invoice_id is null", matterId));
        add(found, "DRAFT_INVOICES", "Invoices still in draft",
                one("select count(*), coalesce(sum(total), 0) from invoices where matter_id = ? and status = 'DRAFT'", matterId));
        add(found, "UNPAID_INVOICES", "Invoices with a balance to pay (RWF)",
                one("select count(*), coalesce(sum(balance), 0) from invoices where matter_id = ? and status in ('ISSUED','PARTIALLY_PAID')", matterId));
        long trust = jdbc.queryForObject("select coalesce(sum(signed_amount), 0) from trust_entries where matter_id = ?", Long.class, matterId);
        if (trust > 0) found.add(new Item("TRUST_HELD", "Money held in trust for this matter (RWF)", 1, trust));
        return new ClosingCheck(found, found.isEmpty());
    }

    private long[] one(String sql, UUID matterId) {
        return jdbc.queryForObject(sql, (rs, i) -> new long[] {rs.getLong(1), rs.getLong(2)}, matterId);
    }

    private static void add(List<Item> into, String code, String label, long[] v) {
        if (v[0] > 0) into.add(new Item(code, label, v[0], v[1]));
    }
}
