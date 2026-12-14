package rw.lexora.billing;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.audit.AuditService;
import rw.lexora.billing.BillingDtos.*;
import rw.lexora.common.api.ApiException;
import rw.lexora.identity.security.CurrentUser;
import rw.lexora.matters.MatterAccessService;
import rw.lexora.matters.MatterService;

/**
 * Invoices: DRAFT (editable composition) -> ISSUED (numbered, frozen) -> PARTIALLY_PAID -> PAID, or VOID.
 * Payments are append-only, idempotent on a client-supplied key, can never exceed the balance, and are applied
 * under a row lock so concurrent requests cannot overpay.
 * Visibility: BILLING_READ and either an accounting role or access to the invoice's matter. Else 404.
 */
@Service
@Transactional
public class InvoiceService {
    static final Set<String> METHODS = Set.of("CASH", "BANK_TRANSFER", "MOBILE_MONEY", "CARD", "CHEQUE");

    private final JdbcTemplate jdbc;
    private final MatterAccessService matters;
    private final AuditService audit;

    public InvoiceService(JdbcTemplate jdbc, MatterAccessService matters, AuditService audit) {
        this.jdbc = jdbc;
        this.matters = matters;
        this.audit = audit;
    }

    private record Row(UUID id, UUID matterId, String status, long total, long paid) {}

    // ---- create / issue / void --------------------------------------------------------------------------

    public InvoiceDetail create(InvoiceRequest req) {
        UUID clientId = jdbc.query("select client_id from matters where id = ?",
                (rs, i) -> rs.getObject(1, UUID.class), req.matterId()).stream().findFirst()
                .orElseThrow(() -> ApiException.notFound("Matter"));
        BigDecimal tax = req.taxRate() == null ? BigDecimal.ZERO : req.taxRate();
        UUID id = jdbc.queryForObject("""
                insert into invoices (matter_id, client_id, tax_rate, due_date, notes, created_by)
                values (?, ?, ?, ?, ?, ?) returning id
                """, UUID.class, req.matterId(), clientId, tax, req.dueDate() == null ? null : Date.valueOf(req.dueDate()),
                req.notes(), CurrentUser.require().id());
        List<Object[]> lines = new ArrayList<>(); // description, quantity, unit, amount
        for (UUID t : distinct(req.timeEntryIds())) {
            int n = jdbc.update("update time_entries set invoice_id = ? where id = ? and matter_id = ? and billable "
                    + "and invoice_id is null", id, t, req.matterId());
            if (n != 1) throw ApiException.badRequest("ENTRY_NOT_BILLABLE", "A time entry is unavailable for this invoice");
            jdbc.query("select work_date, description, hours, hourly_rate from time_entries where id = ?", rs -> {
                lines.add(new Object[] {rs.getDate(1).toLocalDate() + " " + rs.getString(2), rs.getBigDecimal(3),
                        rs.getLong(4), TimeExpenseService.amountOf(rs.getBigDecimal(3), rs.getLong(4))});
            }, t);
        }
        for (UUID e : distinct(req.expenseIds())) {
            int n = jdbc.update("update expenses set invoice_id = ? where id = ? and matter_id = ? and billable "
                    + "and invoice_id is null", id, e, req.matterId());
            if (n != 1) throw ApiException.badRequest("ENTRY_NOT_BILLABLE", "An expense is unavailable for this invoice");
            jdbc.query("select incurred_on, description, amount from expenses where id = ?", rs -> {
                lines.add(new Object[] {"Expense " + rs.getDate(1).toLocalDate() + " " + rs.getString(2),
                        BigDecimal.ONE, rs.getLong(3), rs.getLong(3)});
            }, e);
        }
        if (req.items() != null) {
            for (ManualItem m : req.items()) {
                long amt = m.quantity().multiply(BigDecimal.valueOf(m.unitAmount())).setScale(0, RoundingMode.HALF_UP).longValueExact();
                lines.add(new Object[] {m.description().trim(), m.quantity(), m.unitAmount(), amt});
            }
        }
        if (lines.isEmpty()) throw ApiException.badRequest("NO_ITEMS", "An invoice needs at least one line");
        int no = 1;
        long subtotal = 0;
        for (Object[] l : lines) {
            jdbc.update("insert into invoice_items (invoice_id, line_no, description, quantity, unit_amount, amount) "
                    + "values (?, ?, ?, ?, ?, ?)", id, no++, l[0], l[1], l[2], l[3]);
            subtotal += (long) l[3];
        }
        long taxAmount = BigDecimal.valueOf(subtotal).multiply(tax).divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP).longValueExact();
        jdbc.update("update invoices set subtotal = ?, tax_amount = ?, total = ? where id = ?", subtotal, taxAmount,
                subtotal + taxAmount, id);
        audit.record("INVOICE_CREATED", "INVOICE", id.toString(), Map.of("total", subtotal + taxAmount));
        return detail(id);
    }

    public InvoiceDetail issue(UUID id) {
        Row r = lock(id);
        if (!"DRAFT".equals(r.status())) throw invalid("Only a draft can be issued");
        if (r.total() <= 0) throw ApiException.badRequest("ZERO_TOTAL", "An invoice with no amount cannot be issued");
        LocalDate today = LocalDate.now(MatterService.FIRM_ZONE);
        String number = "LEX-%d-%04d".formatted(today.getYear(), jdbc.queryForObject("select nextval('invoice_number_seq')", Long.class));
        jdbc.update("update invoices set status = 'ISSUED', invoice_number = ?, issued_on = ?, updated_at = now() where id = ?",
                number, Date.valueOf(today), id);
        audit.record("INVOICE_ISSUED", "INVOICE", id.toString(), Map.of("number", number));
        return detail(id);
    }

    public InvoiceDetail voidInvoice(UUID id, VoidRequest req) {
        Row r = lock(id);
        if ("VOID".equals(r.status())) throw invalid("Already void");
        if (r.paid() > 0) throw invalid("An invoice with payments cannot be voided");
        jdbc.update("update invoices set status = 'VOID', void_reason = ?, updated_at = now() where id = ?",
                req.reason().trim(), id);
        jdbc.update("update time_entries set invoice_id = null where invoice_id = ?", id);
        jdbc.update("update expenses set invoice_id = null where invoice_id = ?", id);
        audit.record("INVOICE_VOIDED", "INVOICE", id.toString(), null);
        return detail(id);
    }

    // ---- payments ---------------------------------------------------------------------------------------

    public InvoiceDetail recordPayment(UUID id, PaymentRequest req) {
        String method = req.method().toUpperCase();
        if (!METHODS.contains(method)) throw ApiException.badRequest("INVALID_METHOD", "Unknown payment method");
        Row r = lock(id); // row lock serialises concurrent payments on this invoice
        var existing = jdbc.query("select invoice_id, amount from payments where idempotency_key = ?",
                (rs, i) -> new Object[] {rs.getObject(1, UUID.class), rs.getLong(2)}, req.idempotencyKey());
        if (!existing.isEmpty()) {
            if (existing.get(0)[0].equals(id) && (long) existing.get(0)[1] == req.amount()) return detail(id); // safe retry
            throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED", "This key was used for a different payment");
        }
        if (!"ISSUED".equals(r.status()) && !"PARTIALLY_PAID".equals(r.status())) throw invalid("This invoice cannot take payments");
        long balance = r.total() - r.paid();
        if (req.amount() > balance) {
            throw new ApiException(HttpStatus.CONFLICT, "OVERPAYMENT", "The payment exceeds the balance of " + balance);
        }
        try {
            jdbc.update("""
                    insert into payments (invoice_id, amount, method, reference, paid_on, idempotency_key, recorded_by)
                    values (?, ?, ?, ?, ?, ?, ?)
                    """, id, req.amount(), method, req.reference(), Date.valueOf(req.paidOn()), req.idempotencyKey(),
                    CurrentUser.require().id());
        } catch (DuplicateKeyException e) {
            throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED", "This key was already used");
        }
        long paid = r.paid() + req.amount();
        jdbc.update("update invoices set paid_amount = ?, status = ?, updated_at = now() where id = ?", paid,
                paid == r.total() ? "PAID" : "PARTIALLY_PAID", id);
        audit.record("PAYMENT_RECORDED", "INVOICE", id.toString(), Map.of("amount", req.amount(), "method", method));
        return detail(id);
    }

    // ---- reads ------------------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<InvoiceSummary> list(String status, UUID matterId) {
        UUID me = CurrentUser.require().id();
        return jdbc.query("select i.id from invoices i where (?::text is null or i.status = ?) "
                + "and (?::uuid is null or i.matter_id = ?::uuid) and (? = true or exists (select 1 from matter_assignments a "
                + "where a.matter_id = i.matter_id and a.user_id = ?)) and (i.status <> 'DRAFT' or ? = true) "
                + "order by i.created_at desc limit 300",
                (rs, n) -> summary(rs.getObject(1, UUID.class)), status, status, matterId, matterId,
                TimeExpenseService.seesAllBilling() || CurrentUser.has("MATTER_READ_ALL"), me, CurrentUser.has("BILLING_WRITE"));
    }

    @Transactional(readOnly = true)
    public InvoiceDetail get(UUID id) {
        Row r = row(id);
        if (!visible(r)) throw ApiException.notFound("Invoice");
        return detail(id);
    }

    @Transactional(readOnly = true)
    public Summary summary() {
        LocalDate today = LocalDate.now(MatterService.FIRM_ZONE);
        return jdbc.queryForObject("""
                select coalesce(sum(total - paid_amount) filter (where status in ('ISSUED','PARTIALLY_PAID')), 0),
                       coalesce(sum(total - paid_amount) filter (where status in ('ISSUED','PARTIALLY_PAID') and due_date < ?), 0),
                       (select coalesce(sum(amount), 0) from payments where paid_on >= date_trunc('month', ?::date)),
                       count(*) filter (where status = 'DRAFT'),
                       count(*) filter (where status in ('ISSUED','PARTIALLY_PAID'))
                from invoices
                """, (rs, i) -> new Summary(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getLong(4), rs.getLong(5)),
                Date.valueOf(today), Date.valueOf(today));
    }

    // ---- helpers ----------------------------------------------------------------------------------------

    private static List<UUID> distinct(List<UUID> ids) {
        return ids == null ? List.of() : ids.stream().filter(java.util.Objects::nonNull).distinct().toList();
    }

    private static ApiException invalid(String msg) {
        return new ApiException(HttpStatus.CONFLICT, "INVALID_TRANSITION", msg);
    }

    private Row row(UUID id) {
        return jdbc.query("select id, matter_id, status, total, paid_amount from invoices where id = ?",
                (rs, i) -> new Row(id, rs.getObject(2, UUID.class), rs.getString(3), rs.getLong(4), rs.getLong(5)), id)
                .stream().findFirst().orElseThrow(() -> ApiException.notFound("Invoice"));
    }

    private Row lock(UUID id) {
        row(id);
        return jdbc.query("select id, matter_id, status, total, paid_amount from invoices where id = ? for update",
                (rs, i) -> new Row(id, rs.getObject(2, UUID.class), rs.getString(3), rs.getLong(4), rs.getLong(5)), id).get(0);
    }

    private boolean visible(Row r) {
        if (!CurrentUser.has("BILLING_READ")) return false;
        if ("DRAFT".equals(r.status()) && !CurrentUser.has("BILLING_WRITE")) return false;
        return TimeExpenseService.seesAllBilling() || matters.canRead(r.matterId());
    }

    private InvoiceSummary summary(UUID id) {
        LocalDate today = LocalDate.now(MatterService.FIRM_ZONE);
        return jdbc.queryForObject("""
                select i.*, m.reference, coalesce(c.company_name, trim(coalesce(c.first_name,'') || ' ' || coalesce(c.last_name,''))) as client_name
                from invoices i join matters m on m.id = i.matter_id join clients c on c.id = i.client_id where i.id = ?
                """, (rs, n) -> {
            String st = rs.getString("status");
            LocalDate due = rs.getDate("due_date") == null ? null : rs.getDate("due_date").toLocalDate();
            long total = rs.getLong("total");
            long paid = rs.getLong("paid_amount");
            return new InvoiceSummary(id, rs.getString("invoice_number"), rs.getObject("matter_id", UUID.class),
                    rs.getString("reference"), rs.getString("client_name"), st, total, paid, "VOID".equals(st) ? 0 : total - paid,
                    rs.getDate("issued_on") == null ? null : rs.getDate("issued_on").toLocalDate(), due,
                    due != null && due.isBefore(today) && ("ISSUED".equals(st) || "PARTIALLY_PAID".equals(st)));
        }, id);
    }

    private InvoiceDetail detail(UUID id) {
        InvoiceSummary s = summary(id);
        List<Item> items = jdbc.query("select line_no, description, quantity, unit_amount, amount from invoice_items "
                + "where invoice_id = ? order by line_no", (rs, i) -> new Item(rs.getInt(1), rs.getString(2),
                rs.getBigDecimal(3), rs.getLong(4), rs.getLong(5)), id);
        List<Payment> payments = jdbc.query("""
                select p.id, p.amount, p.method, p.reference, p.paid_on, u.full_name, p.recorded_at from payments p
                join users u on u.id = p.recorded_by where p.invoice_id = ? order by p.recorded_at
                """, (rs, i) -> new Payment(rs.getObject(1, UUID.class), rs.getLong(2), rs.getString(3), rs.getString(4),
                rs.getDate(5).toLocalDate(), rs.getString(6), rs.getTimestamp(7).toInstant()), id);
        var extra = jdbc.queryForObject("select tax_rate, subtotal, tax_amount, notes, void_reason from invoices where id = ?",
                (rs, i) -> new Object[] {rs.getBigDecimal(1), rs.getLong(2), rs.getLong(3), rs.getString(4), rs.getString(5)}, id);
        boolean write = CurrentUser.has("BILLING_WRITE");
        boolean open = "ISSUED".equals(s.status()) || "PARTIALLY_PAID".equals(s.status());
        return new InvoiceDetail(s, (BigDecimal) extra[0], (long) extra[1], (long) extra[2], (String) extra[3],
                (String) extra[4], items, payments, write && "DRAFT".equals(s.status()),
                write && !"VOID".equals(s.status()) && s.paidAmount() == 0,
                CurrentUser.has("PAYMENT_RECORD") && open);
    }
}
