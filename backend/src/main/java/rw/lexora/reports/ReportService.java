package rw.lexora.reports;

import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.matters.MatterService;

/**
 * Read-only firm reports built from real data. Access is by report permission (REPORT_OPERATIONS, REPORT_FINANCE,
 * REPORT_STAFF), enforced on the controller; these are firm-wide by design and are never exposed to portal users.
 * Report queries only aggregate; they never return notes, documents or message text.
 */
@Service
@Transactional(readOnly = true)
public class ReportService {
    public record Point(String label, long a, long b) {}

    public record Report(String title, List<String> columns, List<Section> sections) {}

    public record Section(String heading, List<String> columns, List<Point> rows) {}

    private final JdbcTemplate jdbc;

    public ReportService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }


    public Report operations() {
        List<Point> months = jdbc.query("""
                select to_char(s.m, 'YYYY-MM'),
                       (select count(*) from matters x where date_trunc('month', x.opened_on) = s.m),
                       (select count(*) from matters x where x.closed_on is not null and date_trunc('month', x.closed_on) = s.m)
                from generate_series(date_trunc('month', current_date) - interval '11 months', date_trunc('month', current_date),
                                     interval '1 month') s(m) order by s.m
                """, (rs, i) -> new Point(rs.getString(1), rs.getLong(2), rs.getLong(3)));
        List<Point> byStatus = jdbc.query("select status, count(*), 0 from matters group by status order by count(*) desc",
                (rs, i) -> new Point(rs.getString(1), rs.getLong(2), 0));
        List<Point> byLawyer = jdbc.query("""
                select u.full_name, count(*) filter (where a.role = 'LEAD'), count(*) filter (where a.role = 'SUPPORTING')
                from matter_assignments a join matters m on m.id = a.matter_id and m.status not in ('CLOSED','ARCHIVED')
                join users u on u.id = a.user_id group by u.full_name order by 2 desc, 3 desc, 1
                """, (rs, i) -> new Point(rs.getString(1), rs.getLong(2), rs.getLong(3)));
        List<Point> age = jdbc.query("""
                select b.label, count(m.id), 0 from (values (1,'0-30 days'),(2,'31-90 days'),(3,'91-180 days'),(4,'Over 180 days')) b(n,label)
                left join matters m on m.status not in ('CLOSED','ARCHIVED') and case
                    when current_date - m.opened_on <= 30 then 1 when current_date - m.opened_on <= 90 then 2
                    when current_date - m.opened_on <= 180 then 3 else 4 end = b.n
                group by b.n, b.label order by b.n
                """, (rs, i) -> new Point(rs.getString(1), rs.getLong(2), 0));
        return new Report("Operations", List.of(), List.of(
                new Section("Matters opened and closed by month", List.of("Month", "Opened", "Closed"), months),
                new Section("Matters by status", List.of("Status", "Matters", ""), byStatus),
                new Section("Open matters by age", List.of("Age", "Matters", ""), age),
                new Section("Open workload by lawyer", List.of("Lawyer", "As lead", "As supporting"), byLawyer)));
    }

    public Report finance() {
        LocalDate today = LocalDate.now(MatterService.FIRM_ZONE);
        List<Point> months = jdbc.query("""
                select to_char(s.m, 'YYYY-MM'),
                       (select coalesce(sum(i.total), 0) from invoices i where i.issued_on is not null and i.status <> 'VOID'
                         and date_trunc('month', i.issued_on) = s.m),
                       (select coalesce(sum(p.amount), 0) from payments p where date_trunc('month', p.paid_on) = s.m
                         and not exists (select 1 from payment_reversals rv where rv.payment_id = p.id))
                       - (select coalesce(sum(r.amount), 0) from refunds r where date_trunc('month', r.refunded_on) = s.m)
                from generate_series(date_trunc('month', current_date) - interval '11 months', date_trunc('month', current_date),
                                     interval '1 month') s(m) order by s.m
                """, (rs, i) -> new Point(rs.getString(1), rs.getLong(2), rs.getLong(3)));
        List<Point> aging = jdbc.query("""
                select b.label, count(i.id), coalesce(sum(i.balance), 0)
                from (values (0,'Not yet due'),(1,'1-30 days overdue'),(2,'31-60 days overdue'),(3,'61-90 days overdue'),(4,'Over 90 days overdue')) b(n,label)
                left join invoices i on i.status in ('ISSUED','PARTIALLY_PAID') and case
                    when i.due_date is null or i.due_date >= ? then 0 when ? - i.due_date <= 30 then 1
                    when ? - i.due_date <= 60 then 2 when ? - i.due_date <= 90 then 3 else 4 end = b.n
                group by b.n, b.label order by b.n
                """, (rs, i) -> new Point(rs.getString(1), rs.getLong(2), rs.getLong(3)),
                Date.valueOf(today), Date.valueOf(today), Date.valueOf(today), Date.valueOf(today));
        List<Point> clients = jdbc.query("""
                select coalesce(c.company_name, trim(coalesce(c.first_name,'') || ' ' || coalesce(c.last_name,''))),
                       count(*), sum(i.balance)
                from invoices i join clients c on c.id = i.client_id where i.status in ('ISSUED','PARTIALLY_PAID')
                group by c.id, c.company_name, c.first_name, c.last_name order by 3 desc limit 10
                """, (rs, i) -> new Point(rs.getString(1), rs.getLong(2), rs.getLong(3)));
        List<Point> unbilled = jdbc.query("""
                select 'Unbilled time (billable)', count(*), coalesce(sum(round(hours * hourly_rate)), 0)::bigint
                from time_entries where billable and invoice_id is null
                union all select 'Unbilled expenses (billable)', count(*), coalesce(sum(amount), 0) from expenses where billable and invoice_id is null
                """, (rs, i) -> new Point(rs.getString(1), rs.getLong(2), rs.getLong(3)));
        // Tax the client withheld and paid to the tax authority for us is not cash, so it is kept out of "Collected" and shown here.
        List<Point> withheldByMonth = jdbc.query("""
                select to_char(s.m, 'YYYY-MM'),
                       (select coalesce(sum(p.withheld_amount), 0) from payments p where date_trunc('month', p.paid_on) = s.m
                         and not exists (select 1 from payment_reversals rv where rv.payment_id = p.id)),
                       (select coalesce(sum(c.amount), 0) from credit_notes c where date_trunc('month', c.created_at at time zone 'Africa/Kigali') = s.m)
                from generate_series(date_trunc('month', current_date) - interval '11 months', date_trunc('month', current_date),
                                     interval '1 month') s(m) order by s.m
                """, (rs, i) -> new Point(rs.getString(1), rs.getLong(2), rs.getLong(3)));
        List<Point> withheldByClient = jdbc.query("""
                select coalesce(c.company_name, trim(coalesce(c.first_name,'') || ' ' || coalesce(c.last_name,''))),
                       count(*), sum(p.withheld_amount)
                from payments p join invoices i on i.id = p.invoice_id join clients c on c.id = i.client_id
                where p.withheld_amount > 0 and date_trunc('year', p.paid_on) = date_trunc('year', current_date)
                  and not exists (select 1 from payment_reversals rv where rv.payment_id = p.id)
                group by c.id, c.company_name, c.first_name, c.last_name order by 3 desc limit 20
                """, (rs, i) -> new Point(rs.getString(1), rs.getLong(2), rs.getLong(3)));
        return new Report("Finance (RWF)", List.of(), List.of(
                new Section("Invoiced and collected by month", List.of("Month", "Invoiced", "Collected"), months),
                new Section("Receivables ageing", List.of("Bucket", "Invoices", "Balance"), aging),
                new Section("Largest outstanding balances by client", List.of("Client", "Invoices", "Balance"), clients),
                new Section("Work not yet billed", List.of("Type", "Entries", "Value"), unbilled),
                new Section("Tax withheld by clients and credit notes, by month", List.of("Month", "Tax withheld", "Credit notes"), withheldByMonth),
                new Section("Tax withheld by client, this year", List.of("Client", "Payments", "Tax withheld"), withheldByClient)));
    }

    public Report staff() {
        List<Point> hours = jdbc.query("""
                select u.full_name, coalesce(sum(t.hours) filter (where t.billable), 0)::numeric * 100,
                       coalesce(sum(t.hours) filter (where not t.billable), 0)::numeric * 100
                from time_entries t join users u on u.id = t.user_id
                where t.work_date >= date_trunc('month', current_date) - interval '2 months'
                group by u.full_name order by 2 desc
                """, (rs, i) -> new Point(rs.getString(1), rs.getLong(2), rs.getLong(3)));
        return new Report("Staff time (hours x 100, last 3 months)", List.of(), List.of(
                new Section("Hours logged per person", List.of("Person", "Billable (hours x100)", "Non-billable (hours x100)"), hours)));
    }
}
