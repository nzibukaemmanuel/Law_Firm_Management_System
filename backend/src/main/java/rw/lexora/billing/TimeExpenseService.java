package rw.lexora.billing;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.audit.AuditService;
import rw.lexora.billing.BillingDtos.*;
import rw.lexora.common.api.ApiException;
import rw.lexora.identity.security.CurrentUser;
import rw.lexora.matters.MatterAccessService;

/**
 * Time entries (lawyers log their own time on matters they are assigned to) and expenses (accountants).
 * Entries already placed on an invoice are never editable or re-billable.
 */
@Service
@Transactional
public class TimeExpenseService {
    private final JdbcTemplate jdbc;
    private final MatterAccessService matters;
    private final AuditService audit;

    public TimeExpenseService(JdbcTemplate jdbc, MatterAccessService matters, AuditService audit) {
        this.jdbc = jdbc;
        this.matters = matters;
        this.audit = audit;
    }

    static boolean seesAllBilling() {
        return CurrentUser.has("BILLING_WRITE") || CurrentUser.has("EXPENSE_WRITE") || CurrentUser.has("PAYMENT_RECORD");
    }

    static long amountOf(BigDecimal hours, long rate) {
        return hours.multiply(BigDecimal.valueOf(rate)).setScale(0, RoundingMode.HALF_UP).longValueExact();
    }

    public TimeEntry logTime(TimeEntryRequest req) {
        matters.requireWritable(req.matterId());
        UUID id = jdbc.queryForObject("""
                insert into time_entries (matter_id, user_id, work_date, hours, hourly_rate, billable, description)
                values (?, ?, ?, ?, ?, ?, ?) returning id
                """, UUID.class, req.matterId(), CurrentUser.require().id(), Date.valueOf(req.workDate()), req.hours(),
                req.hourlyRate(), req.billable(), req.description().trim());
        audit.record("TIME_ENTRY_CREATED", "TIME_ENTRY", id.toString(), Map.of("hours", req.hours()));
        return time(id);
    }

    @Transactional(readOnly = true)
    public List<TimeEntry> listTime(UUID matterId, boolean unbilledOnly) {
        UUID me = CurrentUser.require().id();
        boolean all = seesAllBilling();
        boolean read = CurrentUser.has("BILLING_READ");
        return jdbc.query("select id from time_entries t where (?::uuid is null or t.matter_id = ?::uuid) "
                + "and (? = false or (t.invoice_id is null and t.billable)) and (? = true or t.user_id = ? "
                + "or (? = true and exists (select 1 from matter_assignments a where a.matter_id = t.matter_id and a.user_id = ?))) "
                + "order by t.work_date desc, t.created_at desc limit 300",
                (rs, i) -> time(rs.getObject(1, UUID.class)), matterId, matterId, unbilledOnly, all, me, read, me);
    }

    public Expense addExpense(ExpenseRequest req) {
        if (req.matterId() != null && Boolean.FALSE.equals(jdbc.queryForObject(
                "select exists (select 1 from matters where id = ?)", Boolean.class, req.matterId()))) {
            throw ApiException.notFound("Matter");
        }
        UUID id = jdbc.queryForObject("""
                insert into expenses (matter_id, incurred_on, amount, description, billable, created_by)
                values (?, ?, ?, ?, ?, ?) returning id
                """, UUID.class, req.matterId(), Date.valueOf(req.incurredOn()), req.amount(), req.description().trim(),
                req.billable(), CurrentUser.require().id());
        audit.record("EXPENSE_CREATED", "EXPENSE", id.toString(), Map.of("amount", req.amount()));
        return expense(id);
    }

    @Transactional(readOnly = true)
    public List<Expense> listExpenses(UUID matterId, boolean unbilledOnly) {
        UUID me = CurrentUser.require().id();
        return jdbc.query("select id from expenses e where (?::uuid is null or e.matter_id = ?::uuid) "
                + "and (? = false or (e.invoice_id is null and e.billable)) and (? = true or e.created_by = ? "
                + "or (? = true and exists (select 1 from matter_assignments a where a.matter_id = e.matter_id and a.user_id = ?))) "
                + "order by e.incurred_on desc, e.created_at desc limit 300",
                (rs, i) -> expense(rs.getObject(1, UUID.class)), matterId, matterId, unbilledOnly, seesAllBilling(), me,
                CurrentUser.has("BILLING_READ"), me);
    }

    private TimeEntry time(UUID id) {
        return jdbc.queryForObject("""
                select t.*, m.reference, u.full_name from time_entries t join matters m on m.id = t.matter_id
                join users u on u.id = t.user_id where t.id = ?
                """, (rs, i) -> new TimeEntry(id, rs.getObject("matter_id", UUID.class), rs.getString("reference"),
                rs.getObject("user_id", UUID.class), rs.getString("full_name"), rs.getDate("work_date").toLocalDate(),
                rs.getBigDecimal("hours"), rs.getLong("hourly_rate"),
                amountOf(rs.getBigDecimal("hours"), rs.getLong("hourly_rate")), rs.getBoolean("billable"),
                rs.getString("description"), rs.getObject("invoice_id", UUID.class)), id);
    }

    private Expense expense(UUID id) {
        return jdbc.queryForObject("""
                select e.*, m.reference from expenses e left join matters m on m.id = e.matter_id where e.id = ?
                """, (rs, i) -> new Expense(id, rs.getObject("matter_id", UUID.class), rs.getString("reference"),
                rs.getDate("incurred_on").toLocalDate(), rs.getLong("amount"), rs.getString("description"),
                rs.getBoolean("billable"), rs.getObject("invoice_id", UUID.class)), id);
    }
}
