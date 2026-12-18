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
import rw.lexora.approvals.ApprovalService;
import rw.lexora.audit.AuditService;
import rw.lexora.billing.BillingDtos.*;
import rw.lexora.common.api.ApiException;
import rw.lexora.common.api.PageResponse;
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
    /** Methods that leave a trace at the bank or operator: the payment must carry the reference printed on that trace. */
    static final Set<String> TRACEABLE = Set.of("BANK_TRANSFER", "MOBILE_MONEY", "CARD", "CHEQUE");

    private final JdbcTemplate jdbc;
    private final MatterAccessService matters;
    private final AuditService audit;
    private final ApprovalService approvals;

    private final rw.lexora.portal.ClientAlertService alerts;
    private final rw.lexora.notification.NotificationService notifications;
    private final rw.lexora.firm.FirmProfileService firm;

    public InvoiceService(JdbcTemplate jdbc, MatterAccessService matters, AuditService audit, ApprovalService approvals,
                          rw.lexora.portal.ClientAlertService alerts, rw.lexora.notification.NotificationService notifications,
                          rw.lexora.firm.FirmProfileService firm) {
        this.firm = firm;
        this.alerts = alerts;
        this.notifications = notifications;
        this.jdbc = jdbc;
        this.matters = matters;
        this.audit = audit;
        this.approvals = approvals;
    }

    private record Row(UUID id, UUID matterId, String status, long total, long paid, long credited, long withheld, long refunded) {
        /** What the client is still charged for after credit notes. */
        long charge() { return total - credited; }
        /** Cash kept (received less refunded) plus tax withheld on the client's behalf. */
        long settled() { return paid - refunded + withheld; }
        long balance() { return Math.max(0, charge() - settled()); }
        /** Cash that can go back to the client: they have settled more than is now owed, and withholding is not cash. */
        long refundable() { return Math.max(0, Math.min(paid - refunded, settled() - charge())); }
    }

    private static final String ROW_SQL = "select id, matter_id, status, total, paid_amount, credited_amount, withheld_amount, "
            + "refunded_amount from invoices where id = ?";

    private static Row mapRow(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new Row(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3), rs.getLong(4), rs.getLong(5),
                rs.getLong(6), rs.getLong(7), rs.getLong(8));
    }

    /** Moves a numbered, unvoided invoice to the status its amounts imply. */
    private void refreshStatus(UUID id) {
        Row r = row(id);
        String status = r.charge() == 0 ? "CREDITED" : r.settled() >= r.charge() ? "PAID" : r.settled() > 0 ? "PARTIALLY_PAID" : "ISSUED";
        jdbc.update("update invoices set status = ?, updated_at = now() where id = ?", status, id);
    }

    // ---- create / issue / void --------------------------------------------------------------------------

    /** The client and matter an invoice belongs to: a matter fixes the client; otherwise a client is required. */
    private UUID[] owner(UUID clientId, UUID matterId) {
        if (matterId != null) {
            UUID owner = jdbc.query("select client_id from matters where id = ?",
                    (rs, i) -> rs.getObject(1, UUID.class), matterId).stream().findFirst()
                    .orElseThrow(() -> ApiException.notFound("Matter"));
            if (clientId != null && !clientId.equals(owner)) {
                throw ApiException.badRequest("MATTER_CLIENT_MISMATCH", "That matter belongs to a different client");
            }
            clientId = owner;
        } else {
            if (clientId == null) throw ApiException.badRequest("CLIENT_REQUIRED", "Choose the client this invoice is for");
            if (Boolean.FALSE.equals(jdbc.queryForObject("select exists (select 1 from clients where id = ?)", Boolean.class, clientId))) {
                throw ApiException.notFound("Client");
            }
        }
        return new UUID[] {clientId, matterId};
    }

    public InvoiceDetail create(InvoiceRequest req) {
        UUID[] who = owner(req.clientId(), req.matterId());
        UUID clientId = who[0];
        UUID matterId = who[1];
        BigDecimal tax = req.taxRate() == null ? BigDecimal.ZERO : req.taxRate();
        UUID id = jdbc.queryForObject("""
                insert into invoices (matter_id, client_id, tax_rate, due_date, notes, created_by)
                values (?, ?, ?, ?, ?, ?) returning id
                """, UUID.class, matterId, clientId, tax, req.dueDate() == null ? null : Date.valueOf(req.dueDate()),
                req.notes(), CurrentUser.require().id());
        List<Object[]> lines = new ArrayList<>(); // description, quantity, unit, amount
        addEntryLines(id, matterId, req, lines);
        addManualLines(req, lines);
        saveLines(id, lines, tax);
        audit.record("INVOICE_CREATED", "INVOICE", id.toString(), Map.of("total", jdbc.queryForObject("select total from invoices where id = ?", Long.class, id)));
        return detail(id);
    }

    /** Edits a draft. Time and expenses already billed on it stay; the client and matter are fixed while there are any. */
    public InvoiceDetail update(UUID id, InvoiceRequest req) {
        Row r = lock(id);
        if (!"DRAFT".equals(r.status())) {
            throw invalid("Only a draft invoice can be edited. Correct an issued invoice with a credit note.");
        }
        int fixed = entryLineCount(id);
        UUID[] current = jdbc.queryForObject("select client_id, matter_id from invoices where id = ?",
                (rs, i) -> new UUID[] {rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)}, id);
        UUID[] who = owner(req.clientId() != null ? req.clientId() : current[0], req.matterId());
        if (fixed > 0 && (!who[0].equals(current[0]) || !java.util.Objects.equals(who[1], current[1]))) {
            throw new ApiException(HttpStatus.CONFLICT, "ENTRIES_LINKED",
                    "This invoice bills time or expenses of its matter, so its client and matter cannot change. Start a new invoice instead.");
        }
        BigDecimal tax = req.taxRate() == null ? BigDecimal.ZERO : req.taxRate();
        List<Object[]> lines = new ArrayList<>();
        jdbc.query("select description, quantity, unit_amount, amount from invoice_items where invoice_id = ? order by line_no limit ?",
                rs -> { lines.add(new Object[] {rs.getString(1), rs.getBigDecimal(2), rs.getLong(3), rs.getLong(4)}); }, id, fixed);
        addEntryLines(id, who[1], req, lines);
        addManualLines(req, lines);
        jdbc.update("delete from invoice_items where invoice_id = ?", id);
        jdbc.update("update invoices set client_id = ?, matter_id = ?, tax_rate = ?, due_date = ?, notes = ?, updated_at = now() where id = ?",
                who[0], who[1], tax, req.dueDate() == null ? null : Date.valueOf(req.dueDate()), req.notes(), id);
        saveLines(id, lines, tax);
        audit.record("INVOICE_EDITED", "INVOICE", id.toString(), Map.of("total", jdbc.queryForObject("select total from invoices where id = ?", Long.class, id)));
        return detail(id);
    }

    private int entryLineCount(UUID id) {
        return jdbc.queryForObject("select (select count(*) from time_entries where invoice_id = ?) + (select count(*) from expenses where invoice_id = ?)",
                Integer.class, id, id);
    }

    private void addEntryLines(UUID id, UUID matterId, InvoiceRequest req, List<Object[]> lines) {
        for (UUID t : distinct(req.timeEntryIds())) {
            int n = jdbc.update("update time_entries set invoice_id = ? where id = ? and matter_id = ? and billable "
                    + "and invoice_id is null", id, t, matterId);
            if (n != 1) throw ApiException.badRequest("ENTRY_NOT_BILLABLE", "A time entry is unavailable for this invoice");
            jdbc.query("select work_date, description, hours, hourly_rate from time_entries where id = ?", rs -> {
                lines.add(new Object[] {rs.getDate(1).toLocalDate() + " " + rs.getString(2), rs.getBigDecimal(3),
                        rs.getLong(4), TimeExpenseService.amountOf(rs.getBigDecimal(3), rs.getLong(4))});
            }, t);
        }
        for (UUID e : distinct(req.expenseIds())) {
            int n = jdbc.update("update expenses set invoice_id = ? where id = ? and matter_id = ? and billable "
                    + "and invoice_id is null", id, e, matterId);
            if (n != 1) throw ApiException.badRequest("ENTRY_NOT_BILLABLE", "An expense is unavailable for this invoice");
            jdbc.query("select incurred_on, description, amount from expenses where id = ?", rs -> {
                lines.add(new Object[] {"Expense " + rs.getDate(1).toLocalDate() + " " + rs.getString(2),
                        BigDecimal.ONE, rs.getLong(3), rs.getLong(3)});
            }, e);
        }
    }

    private void addManualLines(InvoiceRequest req, List<Object[]> lines) {
        if (req.items() != null) {
            for (ManualItem m : req.items()) {
                long amt = m.quantity().multiply(BigDecimal.valueOf(m.unitAmount())).setScale(0, RoundingMode.HALF_UP).longValueExact();
                lines.add(new Object[] {m.description().trim(), m.quantity(), m.unitAmount(), amt});
            }
        }
    }

    /** Writes the lines in order (billed entries first, then manual ones) and the totals that follow from them and the tax rate. */
    private void saveLines(UUID id, List<Object[]> lines, BigDecimal tax) {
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
        alerts.notifyClient(notifications, jdbc.queryForObject("select client_id from invoices where id = ?", java.util.UUID.class, id),
                "INVOICE_ISSUED", "Your law firm sent you an invoice", "/portal");
        return detail(id);
    }

    /** Voiding an issued invoice waits for a second person's approval; a draft is simply discarded. */
    public Outcome voidInvoice(UUID id, VoidRequest req) {
        Row r = lock(id);
        checkVoidable(r);
        if (approvals.required() && !"DRAFT".equals(r.status())) {
            return pending("INVOICE_VOID", id, "Void invoice " + label(id) + ": " + req.reason().trim(), Map.of("reason", req.reason().trim()));
        }
        return new Outcome(applyVoid(id, req), null);
    }

    private void checkVoidable(Row r) {
        if ("VOID".equals(r.status())) throw invalid("Already void");
        if (r.paid() > 0 || r.credited() > 0 || r.withheld() > 0) throw invalid("An invoice with payments, credit notes or withholding cannot be voided");
    }

    private Outcome pending(String action, UUID id, String summary, Map<String, Object> payload) {
        return new Outcome(null, approvals.submit(action, id, label(id), summary, payload));
    }

    private String label(UUID id) {
        return jdbc.queryForObject("select coalesce(invoice_number, 'draft') from invoices where id = ?", String.class, id);
    }

    InvoiceDetail applyVoid(UUID id, VoidRequest req) {
        Row r = lock(id);
        checkVoidable(r);
        jdbc.update("update invoices set status = 'VOID', void_reason = ?, updated_at = now() where id = ?",
                req.reason().trim(), id);
        jdbc.update("update time_entries set invoice_id = null where invoice_id = ?", id);
        jdbc.update("update expenses set invoice_id = null where invoice_id = ?", id);
        audit.record("INVOICE_VOIDED", "INVOICE", id.toString(), null);
        return detail(id);
    }

    // ---- payments ---------------------------------------------------------------------------------------

    public InvoiceDetail recordPayment(UUID id, PaymentRequest req) {
        return recordPayment(id, req, null);
    }

    /** {@code group} ties together the payments that came from one sum of money shared over several invoices. */
    private InvoiceDetail recordPayment(UUID id, PaymentRequest req, UUID group) {
        String method = req.method().toUpperCase();
        if (!METHODS.contains(method)) throw ApiException.badRequest("INVALID_METHOD", "Unknown payment method");
        String reference = req.reference() == null || req.reference().isBlank() ? null : req.reference().trim();
        if (reference == null && TRACEABLE.contains(method)) {
            throw ApiException.badRequest("REFERENCE_REQUIRED", "Enter the reference from the bank, card or mobile money receipt so the payment can be matched");
        }
        long withheld = req.withheldAmount() == null ? 0 : req.withheldAmount();
        if (req.amount() + withheld <= 0) throw ApiException.badRequest("NOTHING_TO_RECORD", "Enter the amount received or the tax withheld");
        if (withheld > 0 && (req.whtCertificate() == null || req.whtCertificate().isBlank())) {
            throw ApiException.badRequest("CERTIFICATE_REQUIRED", "Enter the withholding tax certificate number");
        }
        requireNotFuture(req.paidOn(), "The payment date cannot be in the future");
        Row r = lock(id); // row lock serialises concurrent payments on this invoice
        var existing = jdbc.query("select invoice_id, amount + excess_to_trust, withheld_amount from payments where idempotency_key = ?",
                (rs, i) -> new Object[] {rs.getObject(1, UUID.class), rs.getLong(2), rs.getLong(3)}, req.idempotencyKey());
        if (!existing.isEmpty()) {
            if (existing.get(0)[0].equals(id) && (long) existing.get(0)[1] == req.amount() && (long) existing.get(0)[2] == withheld) return detail(id); // safe retry
            throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED", "This key was used for a different payment");
        }
        if (!"ISSUED".equals(r.status()) && !"PARTIALLY_PAID".equals(r.status())) throw invalid("This invoice cannot take payments");
        requireNotBeforeIssue(id, req.paidOn());
        requireFreshReference(reference, req.confirmDuplicate());
        long balance = r.balance();
        long excess = Math.max(0, req.amount() + withheld - balance);
        if (excess > 0 && (!Boolean.TRUE.equals(req.excessToTrust()) || excess > req.amount())) {
            // Tax withheld is never an overpayment of cash: only money received can be kept in trust.
            throw new ApiException(HttpStatus.CONFLICT, "OVERPAYMENT", "The payment and tax withheld exceed the balance of " + balance
                    + (excess <= req.amount() ? ". RWF " + excess + " is more than the invoice needs; you can keep it in the client trust account." : ""));
        }
        long applied = req.amount() - excess;
        UUID trustEntry = excess > 0 ? depositExcess(id, excess, method, reference, req.paidOn()) : null;
        try {
            jdbc.update("""
                    insert into payments (invoice_id, amount, withheld_amount, wht_certificate, method, reference, paid_on, idempotency_key, recorded_by,
                                          excess_to_trust, excess_trust_entry_id, split_group)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, id, applied, withheld, withheld > 0 ? req.whtCertificate().trim() : null, method, reference, Date.valueOf(req.paidOn()), req.idempotencyKey(),
                    CurrentUser.require().id(), excess, trustEntry, group);
        } catch (DuplicateKeyException e) {
            throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED", "This key was already used");
        }
        jdbc.update("update invoices set paid_amount = paid_amount + ?, withheld_amount = withheld_amount + ? where id = ?",
                applied, withheld, id);
        refreshStatus(id);
        audit.record("PAYMENT_RECORDED", "INVOICE", id.toString(), Map.of("amount", applied, "withheld", withheld, "method", method, "keptInTrust", excess));
        // An accepted payment claim already tells the client in its own words; every other payment is told here.
        boolean fromClaim = req.idempotencyKey() != null && req.idempotencyKey().startsWith("claim-");
        boolean matched = !fromClaim && matchWaitingClaim(id, req.reference(), req.amount(), req.paidOn(), req.idempotencyKey());
        if (!fromClaim && !matched) tellClientOfPayment(id, applied + withheld); // a matched report was already answered above
        if (!fromClaim) closeClaimIfSettled(id);
        return detail(id);
    }

    /** The invoices of one client that still have a balance, oldest due date first: what one payment can be shared over. */
    @Transactional(readOnly = true)
    public List<OpenInvoice> openInvoicesOf(UUID clientId) {
        LocalDate today = LocalDate.now(MatterService.FIRM_ZONE);
        return jdbc.query("""
                select i.id, i.invoice_number, m.reference, i.due_date, greatest(0, (i.total - i.credited_amount) - (i.paid_amount - i.refunded_amount + i.withheld_amount)) as balance
                from invoices i left join matters m on m.id = i.matter_id
                where i.client_id = ? and i.status in ('ISSUED', 'PARTIALLY_PAID') order by i.due_date nulls last, i.issued_on
                """, (rs, n) -> new OpenInvoice(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
                rs.getDate(4) == null ? null : rs.getDate(4).toLocalDate(), rs.getLong(5), rs.getDate(4) != null && rs.getDate(4).toLocalDate().isBefore(today)), clientId);
    }

    /**
     * One payment shared over several invoices of the same client. Every part follows the same rules as a single payment
     * (dates, references, balances), nothing may be over-paid, and either every part is recorded or none is. Sending the same
     * key again returns the same result without recording anything twice.
     */
    public SplitResult recordSplitPayment(SplitPaymentRequest req) {
        var ids = req.allocations().stream().map(Allocation::invoiceId).toList();
        if (ids.stream().distinct().count() != ids.size()) throw ApiException.badRequest("DUPLICATE_INVOICE", "Each invoice can appear once in a split payment");
        var clients = new java.util.HashSet<UUID>();
        for (UUID id : ids) clients.add(jdbc.query("select client_id from invoices where id = ?", rs -> rs.next() ? rs.getObject(1, UUID.class) : null, id));
        if (clients.contains(null)) throw ApiException.notFound("Invoice");
        if (clients.size() != 1) throw ApiException.badRequest("DIFFERENT_CLIENTS", "A split payment can only cover invoices of one client");
        String reference = req.reference() == null || req.reference().isBlank() ? null : req.reference().trim();
        boolean retry = Boolean.TRUE.equals(jdbc.queryForObject("select exists (select 1 from payments where starts_with(idempotency_key, ?))", Boolean.class, req.idempotencyKey() + "~"));
        if (!retry) requireFreshReference(reference, req.confirmDuplicate()); // checked once for the whole sum, not once per invoice
        UUID group = UUID.nameUUIDFromBytes(("split:" + req.idempotencyKey()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        long total = 0;
        var applied = new java.util.ArrayList<SplitApplied>();
        int n = 0;
        for (Allocation a : req.allocations()) {
            var one = new PaymentRequest(a.amount(), a.withheldAmount(), a.whtCertificate(), req.method(), reference, req.paidOn(),
                    req.idempotencyKey() + "~" + (++n), true, false);
            InvoiceDetail d = recordPayment(a.invoiceId(), one, group);
            long w = a.withheldAmount() == null ? 0 : a.withheldAmount();
            total += a.amount();
            applied.add(new SplitApplied(a.invoiceId(), d.summary().invoiceNumber(), a.amount(), w, d.summary().status(), d.summary().balance()));
        }
        audit.record("PAYMENT_SPLIT_RECORDED", "CLIENT", clients.iterator().next().toString(), Map.of("invoices", ids.size(), "total", total));
        return new SplitResult(group, total, applied);
    }

    /** Puts money received above an invoice balance into the invoice client trust account and returns the trust entry. */
    private UUID depositExcess(UUID invoiceId, long excess, String method, String reference, LocalDate paidOn) {
        UUID client = jdbc.queryForObject("select client_id from invoices where id = ?", UUID.class, invoiceId);
        UUID actor = CurrentUser.require().id();
        jdbc.update("insert into trust_accounts (client_id) values (?) on conflict do nothing", client);
        jdbc.queryForObject("select balance from trust_accounts where client_id = ? for update", Long.class, client);
        UUID entry = jdbc.queryForObject("""
                insert into trust_entries (client_id, kind, signed_amount, method, reference, description, entry_date, recorded_by)
                values (?, 'DEPOSIT', ?, ?, ?, ?, ?, ?) returning id
                """, UUID.class, client, excess, method, reference, "Paid above the balance of invoice " + label(invoiceId), Date.valueOf(paidOn), actor);
        jdbc.update("update trust_accounts set balance = balance + ?, updated_at = now() where client_id = ?", excess, client);
        audit.record("TRUST_DEPOSIT_RECORDED", "TRUST_ENTRY", entry.toString(), Map.of("clientId", client.toString(), "amount", excess, "invoiceId", invoiceId.toString()));
        return entry;
    }

    /** Where a payment reference has been used before: the invoice, the amount and the date. Case and spaces do not matter. */
    public record ReferenceUse(String invoiceNumber, long amount, LocalDate paidOn) {}

    @Transactional(readOnly = true)
    public java.util.List<ReferenceUse> referenceUses(String reference) {
        if (reference == null || reference.isBlank()) return java.util.List.of();
        return jdbc.query("""
                select i.invoice_number, p.amount, p.paid_on from payments p join invoices i on i.id = p.invoice_id
                where lower(btrim(p.reference)) = lower(btrim(?)) order by p.paid_on desc, p.recorded_at desc limit 5
                """, (rs, n) -> new ReferenceUse(rs.getString(1), rs.getLong(2), rs.getDate(3).toLocalDate()), reference);
    }

    /** A reference seen before usually means the same money is being entered twice; the person must confirm it is not. */
    private void requireFreshReference(String reference, Boolean confirmed) {
        if (reference == null || Boolean.TRUE.equals(confirmed)) return;
        var uses = referenceUses(reference);
        if (uses.isEmpty()) return;
        ReferenceUse u = uses.get(0);
        throw new ApiException(HttpStatus.CONFLICT, "DUPLICATE_REFERENCE", "The reference " + reference + " was already used on invoice "
                + u.invoiceNumber() + " (RWF " + String.format("%,d", u.amount()) + " on " + u.paidOn() + "). Check it is not the same payment entered twice.");
    }

    /**
     * A payment keyed in by staff may be the very money the client reported. When the claim's reference matches (or the claim has
     * none and the amount and date match), the claim is marked accepted so the same money is not entered a second time.
     * Returns true when a claim was matched.
     */
    /** The receipt the client sent with their report is kept as proof of the payment that settles it. */
    public void keepClaimReceiptAsProof(UUID claimId, String paymentKey) {
        jdbc.update("""
                insert into payment_proofs (payment_id, filename, content_type, size_bytes, sha256, storage_key, uploaded_by)
                select (select id from payments where idempotency_key = ?), c.receipt_name, c.receipt_type, c.receipt_size, c.receipt_sha256, c.storage_key, c.created_by
                from payment_claims c where c.id = ? and exists (select 1 from payments where idempotency_key = ?)
                """, paymentKey, claimId, paymentKey);
    }

    private boolean matchWaitingClaim(UUID invoiceId, String reference, long amount, LocalDate paidOn, String paymentKey) {
        WaitingClaim c = waitingClaim(invoiceId);
        if (c == null) return false;
        boolean sameReference = reference != null && c.reference() != null && reference.trim().equalsIgnoreCase(c.reference().trim());
        boolean sameMoney = c.reference() == null && c.amount() == amount && c.paidOn().equals(paidOn);
        if (!sameReference && !sameMoney) return false;
        jdbc.update("update payment_claims set status = 'ACCEPTED', decided_by = ?, decided_at = now() where id = ? and status = 'WAITING'",
                CurrentUser.require().id(), c.id());
        keepClaimReceiptAsProof(c.id(), paymentKey);
        audit.record("PAYMENT_CLAIM_ACCEPTED", "INVOICE", invoiceId.toString(), Map.of("claimId", c.id().toString(), "amount", amount, "matchedBy", "STAFF_ENTRY"));
        alerts.notifyClient(notifications, jdbc.queryForObject("select client_id from invoices where id = ?", UUID.class, invoiceId),
                "PAYMENT_CLAIM_ACCEPTED", "The firm confirmed your payment. Thank you.", "/portal");
        return true;
    }

    /** When the invoice is fully settled, a payment report still waiting is answered, so the client is not left waiting for nothing. */
    private void closeClaimIfSettled(UUID invoiceId) {
        String status = jdbc.queryForObject("select status from invoices where id = ?", String.class, invoiceId);
        if (!"PAID".equals(status) && !"CREDITED".equals(status)) return;
        WaitingClaim c = waitingClaim(invoiceId);
        if (c == null) return;
        jdbc.update("""
                update payment_claims set status = 'REJECTED', reject_reason = ?, decided_by = ?, decided_at = now()
                where id = ? and status = 'WAITING'
                """, "The invoice was fully settled before the firm reviewed this report. Nothing more is due.", CurrentUser.require().id(), c.id());
        audit.record("PAYMENT_CLAIM_REJECTED", "INVOICE", invoiceId.toString(), Map.of("claimId", c.id().toString(), "reason", "INVOICE_SETTLED"));
        alerts.notifyClient(notifications, jdbc.queryForObject("select client_id from invoices where id = ?", UUID.class, invoiceId),
                "PAYMENT_CLAIM_REJECTED", "The invoice is already fully paid, so your payment report was closed. See the portal.", "/portal");
    }

    /** A date typed by hand must not be later than today (firm time): a future date would count money that has not arrived. */
    private static void requireNotFuture(LocalDate date, String message) {
        if (date.isAfter(LocalDate.now(MatterService.FIRM_ZONE))) throw ApiException.badRequest("INVALID_DATE", message);
    }

    /** Money cannot have been paid on an invoice before the invoice existed. */
    private void requireNotBeforeIssue(UUID id, LocalDate paidOn) {
        LocalDate issued = jdbc.query("select issued_on from invoices where id = ?", rs -> rs.next() && rs.getDate(1) != null ? rs.getDate(1).toLocalDate() : null, id);
        if (issued != null && paidOn.isBefore(issued)) {
            throw ApiException.badRequest("PAID_BEFORE_ISSUE", "The payment date is before the invoice was issued on " + issued);
        }
    }

    /** The client is told what was received and what is left, in the portal and (if they chose emails) by a short email without amounts. */
    private void tellClientOfPayment(UUID id, long received) {
        jdbc.query("select client_id, invoice_number, balance from invoices where id = ?", rs -> {
            long left = rs.getLong(3);
            String title = "Payment of RWF %,d recorded on invoice %s. %s".formatted(received, rs.getString(2),
                    left > 0 ? "Still to pay: RWF %,d.".formatted(left) : "The invoice is now fully paid. Thank you.");
            alerts.notifyClient(notifications, rs.getObject(1, UUID.class), "PAYMENT_RECEIVED", title, "/portal");
        }, id);
    }

    /**
     * Pays an invoice from the client's trust money (the trust ledger has already checked its own balance). Recorded as a
     * payment by method TRUST, once per key, and never above the balance. Returns the client the invoice belongs to.
     */
    public UUID applyTrustPayment(UUID id, long amount, String key, UUID actor) {
        Row r = lock(id);
        if (!"ISSUED".equals(r.status()) && !"PARTIALLY_PAID".equals(r.status())) throw invalid("This invoice cannot take payments");
        if (amount > r.balance()) {
            throw new ApiException(HttpStatus.CONFLICT, "OVERPAYMENT", "The transfer exceeds the invoice balance of " + r.balance());
        }
        jdbc.update("""
                insert into payments (invoice_id, amount, withheld_amount, method, reference, paid_on, idempotency_key, recorded_by)
                values (?, ?, 0, 'TRUST', 'Client trust account', ?, ?, ?)
                """, id, amount, Date.valueOf(LocalDate.now(MatterService.FIRM_ZONE)), key, actor);
        jdbc.update("update invoices set paid_amount = paid_amount + ? where id = ?", amount, id);
        refreshStatus(id);
        audit.record("PAYMENT_RECORDED", "INVOICE", id.toString(), Map.of("amount", amount, "method", "TRUST"));
        closeClaimIfSettled(id);
        return jdbc.queryForObject("select client_id from invoices where id = ?", UUID.class, id);
    }

    /** A credit note lowers what the client owes. If they have already paid, the excess becomes refundable. */
    public Outcome issueCreditNote(UUID id, CreditNoteRequest req) {
        checkCredit(lock(id), req);
        if (!approvals.required()) return new Outcome(applyCreditNote(id, req, CurrentUser.require().id()), null);
        return pending("CREDIT_NOTE", id, "Credit note of RWF " + req.amount() + " on " + label(id) + ": " + req.reason().trim(),
                Map.of("amount", req.amount(), "reason", req.reason().trim()));
    }

    private void checkCredit(Row r, CreditNoteRequest req) {
        if ("DRAFT".equals(r.status()) || "VOID".equals(r.status())) throw invalid("Credit notes apply to issued invoices; edit or void a draft instead");
        if (req.amount() > r.charge()) {
            throw new ApiException(HttpStatus.CONFLICT, "CREDIT_TOO_LARGE", "A credit note cannot exceed the remaining " + r.charge() + " on this invoice");
        }
    }

    InvoiceDetail applyCreditNote(UUID id, CreditNoteRequest req, UUID actor) {
        Row r = lock(id);
        checkCredit(r, req);
        String number = "CN-%d-%04d".formatted(LocalDate.now(MatterService.FIRM_ZONE).getYear(),
                jdbc.queryForObject("select nextval('credit_note_seq')", Long.class));
        jdbc.update("insert into credit_notes (credit_number, invoice_id, amount, reason, created_by) values (?, ?, ?, ?, ?)",
                number, id, req.amount(), req.reason().trim(), actor);
        jdbc.update("update invoices set credited_amount = credited_amount + ? where id = ?", req.amount(), id);
        refreshStatus(id);
        audit.record("CREDIT_NOTE_ISSUED", "INVOICE", id.toString(), Map.of("number", number, "amount", req.amount()));
        closeClaimIfSettled(id);
        return detail(id);
    }

    /** Reversing a payment waits for a second person's approval when the firm asks for that, like a refund. */
    public Outcome reversePayment(UUID invoiceId, UUID paymentId, ReversalRequest req) {
        Row r = lock(invoiceId);
        if (!approvals.required()) return new Outcome(applyPaymentReversal(invoiceId, paymentId, req.reason(), CurrentUser.require().id()), null);
        if (r.paid() == 0) throw invalid("This invoice has no payments to reverse");
        Map<String, Object> payload = new java.util.LinkedHashMap<>();
        payload.put("paymentId", paymentId.toString());
        payload.put("reason", req.reason().trim());
        return pending("PAYMENT_REVERSAL", invoiceId, "Reverse a payment on " + label(invoiceId) + ": " + req.reason().trim(), payload);
    }

    /**
     * Takes a wrongly recorded payment out of the books. The payment row stays, with a reversal that says who, when and why.
     * Payments from trust money are reversed in the trust ledger; a payment that was partly refunded needs that refund undone first.
     */
    InvoiceDetail applyPaymentReversal(UUID invoiceId, UUID paymentId, String reason, UUID actor) {
        Row r = lock(invoiceId);
        if ("VOID".equals(r.status()) || "DRAFT".equals(r.status())) throw invalid("This invoice cannot take a payment reversal");
        var pay = jdbc.query("select amount, withheld_amount, method, excess_trust_entry_id from payments where id = ? and invoice_id = ? for update",
                (rs, i) -> new Object[] {rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getObject(4, UUID.class)}, paymentId, invoiceId).stream().findFirst()
                .orElseThrow(() -> ApiException.notFound("Payment"));
        long amount = (long) pay[0];
        long withheld = (long) pay[1];
        if ("TRUST".equals(pay[2])) throw invalid("A payment from trust money is reversed in the trust ledger");
        if (jdbc.queryForObject("select count(*) from payment_reversals where payment_id = ?", Integer.class, paymentId) > 0) {
            throw new ApiException(HttpStatus.CONFLICT, "ALREADY_REVERSED", "This payment was already reversed");
        }
        if (pay[3] != null && jdbc.queryForObject("select count(*) from trust_entries where reverses_id = ?", Integer.class, pay[3]) == 0) {
            throw new ApiException(HttpStatus.CONFLICT, "EXCESS_IN_TRUST", "Part of this payment was kept in the client trust account. Reverse that trust deposit first, then reverse the payment.");
        }
        if (r.paid() - amount < r.refunded()) {
            throw new ApiException(HttpStatus.CONFLICT, "REFUND_EXISTS", "Part of this money was refunded to the client, so the payment cannot be reversed");
        }
        jdbc.update("insert into payment_reversals (payment_id, reason, reversed_by) values (?, ?, ?)", paymentId, reason.trim(), actor);
        jdbc.update("update invoices set paid_amount = paid_amount - ?, withheld_amount = withheld_amount - ? where id = ?", amount, withheld, invoiceId);
        refreshStatus(invoiceId);
        audit.record("PAYMENT_REVERSED", "INVOICE", invoiceId.toString(), Map.of("paymentId", paymentId.toString(), "amount", amount, "withheld", withheld));
        jdbc.query("select client_id, invoice_number, balance from invoices where id = ?", rs -> {
            alerts.notifyClient(notifications, rs.getObject(1, UUID.class), "PAYMENT_REVERSED",
                    "The firm corrected a payment of RWF %,d on invoice %s. Still to pay: RWF %,d.".formatted(amount + withheld, rs.getString(2), rs.getLong(3)), "/portal");
        }, invoiceId);
        return detail(invoiceId);
    }

    /** Cash returned to the client. Only what they have paid beyond what is now owed can be refunded. */
    public Outcome recordRefund(UUID id, RefundRequest req) {
        String method = req.method().toUpperCase();
        if (!METHODS.contains(method)) throw ApiException.badRequest("INVALID_METHOD", "Unknown payment method");
        requireNotFuture(req.refundedOn(), "The refund date cannot be in the future");
        Row r = lock(id);
        if (!approvals.required()) return new Outcome(applyRefund(id, req, CurrentUser.require().id()), null);
        checkRefund(r, req);
        Map<String, Object> payload = new java.util.LinkedHashMap<>();
        payload.put("amount", req.amount());
        payload.put("method", method);
        payload.put("reference", req.reference());
        payload.put("refundedOn", req.refundedOn().toString());
        payload.put("reason", req.reason().trim());
        payload.put("idempotencyKey", req.idempotencyKey());
        return pending("REFUND", id, "Refund of RWF " + req.amount() + " on " + label(id) + ": " + req.reason().trim(), payload);
    }

    private void checkRefund(Row r, RefundRequest req) {
        if ("DRAFT".equals(r.status()) || "VOID".equals(r.status())) throw invalid("This invoice cannot be refunded");
        if (req.amount() > r.refundable()) {
            throw new ApiException(HttpStatus.CONFLICT, "REFUND_TOO_LARGE", "Only " + r.refundable() + " has been overpaid and can be refunded");
        }
    }

    InvoiceDetail applyRefund(UUID id, RefundRequest req, UUID actor) {
        String method = req.method().toUpperCase();
        Row r = lock(id);
        var existing = jdbc.query("select invoice_id, amount from refunds where idempotency_key = ?",
                (rs, i) -> new Object[] {rs.getObject(1, UUID.class), rs.getLong(2)}, req.idempotencyKey());
        if (!existing.isEmpty()) {
            if (existing.get(0)[0].equals(id) && (long) existing.get(0)[1] == req.amount()) return detail(id); // safe retry
            throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED", "This key was used for a different refund");
        }
        checkRefund(r, req);
        jdbc.update("""
                insert into refunds (invoice_id, amount, method, reference, refunded_on, reason, idempotency_key, recorded_by)
                values (?, ?, ?, ?, ?, ?, ?, ?)""", id, req.amount(), method, req.reference(), Date.valueOf(req.refundedOn()),
                req.reason().trim(), req.idempotencyKey(), actor);
        jdbc.update("update invoices set refunded_amount = refunded_amount + ? where id = ?", req.amount(), id);
        refreshStatus(id);
        audit.record("REFUND_RECORDED", "INVOICE", id.toString(), Map.of("amount", req.amount(), "method", method));
        return detail(id);
    }

    // ---- reads ------------------------------------------------------------------------------------------

    private static final String CLIENT_NAME = "coalesce(c.company_name, trim(coalesce(c.first_name,'') || ' ' || coalesce(c.last_name,'')))";

    /** A WHERE clause with its arguments, shared by the plain list and the paged list. */
    private record Filter(String where, List<Object> args) {}

    /** Same visibility rules as always: assigned matters (or all, for billing staff), and drafts only for BILLING_WRITE. */
    private Filter filter(String status, UUID matterId, String q) {
        StringBuilder w = new StringBuilder(" where true");
        List<Object> args = new ArrayList<>();
        if (status != null) { w.append(" and i.status = ?"); args.add(status); }
        if (matterId != null) { w.append(" and i.matter_id = ?"); args.add(matterId); }
        if (!(TimeExpenseService.seesAllBilling() || CurrentUser.has("MATTER_READ_ALL"))) {
            // A matter invoice is visible to the matter's lawyers; a client-level invoice to anyone assigned to one of that client's matters.
            w.append(" and (exists (select 1 from matter_assignments a where a.matter_id = i.matter_id and a.user_id = ?)"
                    + " or (i.matter_id is null and exists (select 1 from matters mm join matter_assignments a2 on a2.matter_id = mm.id"
                    + " where mm.client_id = i.client_id and a2.user_id = ?)))");
            args.add(CurrentUser.require().id());
            args.add(CurrentUser.require().id());
        }
        if (!CurrentUser.has("BILLING_WRITE")) w.append(" and i.status <> 'DRAFT'");
        // Search: every word must appear in the number, matter, client or status (at most 8 words).
        if (q != null) {
            String[] words = q.trim().toLowerCase().split("\\s+");
            for (int i = 0; i < Math.min(words.length, 8); i++) {
                if (words[i].isEmpty()) continue;
                w.append(" and lower(coalesce(i.invoice_number,'') || ' ' || coalesce(m.reference, '') || ' ' || " + CLIENT_NAME
                        + " || ' ' || replace(i.status,'_',' ')) like ? escape '\\'");
                args.add("%" + words[i].replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%");
            }
        }
        return new Filter(w.toString(), args);
    }

    @Transactional(readOnly = true)
    public List<InvoiceSummary> list(String status, UUID matterId) {
        Filter f = filter(status, matterId, null);
        LocalDate today = LocalDate.now(MatterService.FIRM_ZONE);
        return jdbc.query(SUMMARY_SELECT + f.where() + " order by i.created_at desc limit 300",
                (rs, n) -> mapSummary(rs, today), f.args().toArray());
    }

    /** One page of invoices (newest first) with the total; {@code q} searches number, matter, client and status. */
    @Transactional(readOnly = true)
    public PageResponse<InvoiceSummary> page(String status, UUID matterId, String q, int page, int size) {
        if (page < 0 || size < 1 || size > 100) throw ApiException.badRequest("INVALID_PAGE", "Page must be 0 or more and size 1 to 100");
        Filter f = filter(status, matterId, q);
        LocalDate today = LocalDate.now(MatterService.FIRM_ZONE);
        Long total = jdbc.queryForObject("select count(*) " + SUMMARY_FROM + f.where(), Long.class, f.args().toArray());
        List<Object> args = new ArrayList<>(f.args());
        args.add(size);
        args.add((long) page * size);
        List<InvoiceSummary> items = jdbc.query(SUMMARY_SELECT + f.where() + " order by i.created_at desc, i.id limit ? offset ?",
                (rs, n) -> mapSummary(rs, today), args.toArray());
        long count = total == null ? 0 : total;
        return new PageResponse<>(items, page, size, count, (int) ((count + size - 1) / size));
    }

    @Transactional(readOnly = true)
    public InvoiceDetail get(UUID id) {
        Row r = row(id);
        if (!visible(r)) throw ApiException.notFound("Invoice");
        return detail(id);
    }

    /** A printable invoice. Drafts have no number yet and are not given out. The download is audited. */
    @Transactional
    public byte[] pdf(UUID id) {
        InvoiceDetail d = get(id);
        if ("DRAFT".equals(d.summary().status())) throw invalid("Issue the invoice before downloading it");
        try {
            byte[] bytes = InvoicePdf.render(d, firm.get());
            audit.record("INVOICE_DOWNLOADED", "INVOICE", id.toString(), Map.of("number", d.summary().invoiceNumber()));
            return bytes;
        } catch (java.io.IOException e) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "PDF_FAILED", "The invoice could not be produced");
        }
    }

    /**
     * The client's own printable invoice, for the portal. The caller passes the client taken from the signed-in
     * portal user; an invoice of anyone else, or one that is not issued yet, is "not found". The download is audited.
     */
    @Transactional
    public byte[] pdfForClient(UUID id, UUID clientId) {
        Boolean mine = jdbc.queryForObject("""
                select exists (select 1 from invoices where id = ? and client_id = ?
                               and status in ('ISSUED','PARTIALLY_PAID','PAID','CREDITED'))
                """, Boolean.class, id, clientId);
        if (!Boolean.TRUE.equals(mine)) throw ApiException.notFound("Invoice");
        try {
            InvoiceDetail d = detail(id);
            byte[] bytes = InvoicePdf.render(d, firm.get());
            audit.record("PORTAL_INVOICE_DOWNLOADED", "INVOICE", id.toString(), Map.of("number", d.summary().invoiceNumber()));
            return bytes;
        } catch (java.io.IOException e) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "PDF_FAILED", "The invoice could not be produced");
        }
    }

    @Transactional(readOnly = true)
    public Summary summary() {
        LocalDate today = LocalDate.now(MatterService.FIRM_ZONE);
        return jdbc.queryForObject("""
                select coalesce(sum(balance) filter (where status in ('ISSUED','PARTIALLY_PAID')), 0),
                       coalesce(sum(balance) filter (where status in ('ISSUED','PARTIALLY_PAID') and due_date < ?), 0),
                       (select coalesce(sum(p.amount), 0) from payments p where p.paid_on >= date_trunc('month', ?::date) and p.paid_on <= ?::date
                          and not exists (select 1 from payment_reversals rv where rv.payment_id = p.id))
                         - (select coalesce(sum(amount), 0) from refunds where refunded_on >= date_trunc('month', ?::date) and refunded_on <= ?::date),
                       count(*) filter (where status = 'DRAFT'),
                       count(*) filter (where status in ('ISSUED','PARTIALLY_PAID')),
                       (select coalesce(sum(p.withheld_amount), 0) from payments p where p.paid_on >= date_trunc('month', ?::date) and p.paid_on <= ?::date
                          and not exists (select 1 from payment_reversals rv where rv.payment_id = p.id)),
                       (select coalesce(sum(c.amount), 0) from credit_notes c where c.created_at >= date_trunc('month', ?::date) and c.created_at::date <= ?::date)
                from invoices
                """, (rs, i) -> new Summary(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getLong(4), rs.getLong(5), rs.getLong(6), rs.getLong(7)),
                Date.valueOf(today), Date.valueOf(today), Date.valueOf(today), Date.valueOf(today), Date.valueOf(today),
                Date.valueOf(today), Date.valueOf(today), Date.valueOf(today), Date.valueOf(today));
    }

    // ---- helpers ----------------------------------------------------------------------------------------

    private static List<UUID> distinct(List<UUID> ids) {
        return ids == null ? List.of() : ids.stream().filter(java.util.Objects::nonNull).distinct().toList();
    }

    private static ApiException invalid(String msg) {
        return new ApiException(HttpStatus.CONFLICT, "INVALID_TRANSITION", msg);
    }

    private Row row(UUID id) {
        return jdbc.query(ROW_SQL, InvoiceService::mapRow, id).stream().findFirst().orElseThrow(() -> ApiException.notFound("Invoice"));
    }

    private Row lock(UUID id) {
        row(id);
        return jdbc.query(ROW_SQL + " for update", InvoiceService::mapRow, id).get(0);
    }

    /** The one payment report from the client that still waits for the firm, shown only to people who can confirm payments. */
    private WaitingClaim waitingClaim(UUID invoiceId) {
        return jdbc.query("""
                select id, amount, method, reference, paid_on, created_at from payment_claims where invoice_id = ? and status = 'WAITING'
                """, rs -> rs.next() ? new WaitingClaim(rs.getObject(1, UUID.class), rs.getLong(2), rs.getString(3), rs.getString(4),
                rs.getDate(5).toLocalDate(), rs.getTimestamp(6).toInstant()) : null, invoiceId);
    }

    private boolean visible(Row r) {
        if (!CurrentUser.has("BILLING_READ")) return false;
        if ("DRAFT".equals(r.status()) && !CurrentUser.has("BILLING_WRITE")) return false;
        if (TimeExpenseService.seesAllBilling()) return true;
        if (r.matterId() != null) return matters.canRead(r.matterId());
        return CurrentUser.has("MATTER_READ_ALL") || Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists (select 1 from invoices i join matters m on m.client_id = i.client_id "
                + "join matter_assignments a on a.matter_id = m.id where i.id = ? and a.user_id = ?)",
                Boolean.class, r.id(), CurrentUser.require().id()));
    }

    /** One statement for both the list and a single invoice, so the list needs no per-row follow-up query. */
    private static final String SUMMARY_FROM =
            "from invoices i left join matters m on m.id = i.matter_id join clients c on c.id = i.client_id";
    private static final String SUMMARY_SELECT = "select i.*, m.reference, " + CLIENT_NAME + " as client_name " + SUMMARY_FROM;

    private InvoiceSummary summary(UUID id) {
        LocalDate today = LocalDate.now(MatterService.FIRM_ZONE);
        return jdbc.queryForObject(SUMMARY_SELECT + " where i.id = ?", (rs, n) -> mapSummary(rs, today), id);
    }

    private static InvoiceSummary mapSummary(java.sql.ResultSet rs, LocalDate today) throws java.sql.SQLException {
        String st = rs.getString("status");
        LocalDate due = rs.getDate("due_date") == null ? null : rs.getDate("due_date").toLocalDate();
        return new InvoiceSummary(rs.getObject("id", UUID.class), rs.getString("invoice_number"),
                rs.getObject("matter_id", UUID.class), rs.getString("reference"), rs.getString("client_name"), st,
                rs.getLong("total"), rs.getLong("paid_amount"), "VOID".equals(st) ? 0 : rs.getLong("balance"),
                rs.getDate("issued_on") == null ? null : rs.getDate("issued_on").toLocalDate(), due,
                due != null && due.isBefore(today) && ("ISSUED".equals(st) || "PARTIALLY_PAID".equals(st)),
                rs.getObject("client_id", UUID.class));
    }

    private InvoiceDetail detail(UUID id) {
        InvoiceSummary s = summary(id);
        List<Item> items = jdbc.query("select line_no, description, quantity, unit_amount, amount from invoice_items "
                + "where invoice_id = ? order by line_no", (rs, i) -> new Item(rs.getInt(1), rs.getString(2),
                rs.getBigDecimal(3), rs.getLong(4), rs.getLong(5)), id);
        List<Payment> payments = jdbc.query("""
                select p.id, p.amount, p.withheld_amount, p.wht_certificate, p.method, p.reference, p.paid_on, u.full_name, p.recorded_at,
                       r.id is not null, r.reason, r.reversed_at, p.receipt_number, p.excess_to_trust,
                       case when p.split_group is null then 0 else (select count(*) from payments s where s.split_group = p.split_group) end
                from payments p join users u on u.id = p.recorded_by left join payment_reversals r on r.payment_id = p.id
                where p.invoice_id = ? order by p.recorded_at
                """, (rs, i) -> new Payment(rs.getObject(1, UUID.class), rs.getLong(2), rs.getLong(3), rs.getString(4), rs.getString(5),
                rs.getString(6), rs.getDate(7).toLocalDate(), rs.getString(8), rs.getTimestamp(9).toInstant(), rs.getBoolean(10),
                rs.getString(11), rs.getTimestamp(12) == null ? null : rs.getTimestamp(12).toInstant(), rs.getString(13), rs.getLong(14), rs.getInt(15), new java.util.ArrayList<>()), id);
        jdbc.query("""
                select pr.payment_id, pr.id, pr.filename, pr.size_bytes, u.full_name, pr.uploaded_at from payment_proofs pr
                join payments p on p.id = pr.payment_id join users u on u.id = pr.uploaded_by where p.invoice_id = ? order by pr.uploaded_at
                """, (org.springframework.jdbc.core.RowCallbackHandler) rs -> {
            UUID payment = rs.getObject(1, UUID.class);
            Proof proof = new Proof(rs.getObject(2, UUID.class), rs.getString(3), rs.getLong(4), rs.getString(5), rs.getTimestamp(6).toInstant());
            payments.stream().filter(p -> p.id().equals(payment)).findFirst().ifPresent(p -> p.proofs().add(proof));
        }, id);
        List<CreditNote> credits = jdbc.query("""
                select c.id, c.credit_number, c.amount, c.reason, u.full_name, c.created_at from credit_notes c
                join users u on u.id = c.created_by where c.invoice_id = ? order by c.created_at
                """, (rs, i) -> new CreditNote(rs.getObject(1, UUID.class), rs.getString(2), rs.getLong(3), rs.getString(4),
                rs.getString(5), rs.getTimestamp(6).toInstant()), id);
        List<Refund> refunds = jdbc.query("""
                select f.id, f.amount, f.method, f.reference, f.refunded_on, f.reason, u.full_name, f.recorded_at from refunds f
                join users u on u.id = f.recorded_by where f.invoice_id = ? order by f.recorded_at
                """, (rs, i) -> new Refund(rs.getObject(1, UUID.class), rs.getLong(2), rs.getString(3), rs.getString(4),
                rs.getDate(5).toLocalDate(), rs.getString(6), rs.getString(7), rs.getTimestamp(8).toInstant()), id);
        Row row = row(id);
        var extra = jdbc.queryForObject("select tax_rate, subtotal, tax_amount, notes, void_reason from invoices where id = ?",
                (rs, i) -> new Object[] {rs.getBigDecimal(1), rs.getLong(2), rs.getLong(3), rs.getString(4), rs.getString(5)}, id);
        boolean write = CurrentUser.has("BILLING_WRITE");
        boolean open = "ISSUED".equals(s.status()) || "PARTIALLY_PAID".equals(s.status());
        return new InvoiceDetail(s, (BigDecimal) extra[0], (long) extra[1], (long) extra[2], (String) extra[3],
                (String) extra[4], items, payments, write && "DRAFT".equals(s.status()),
                write && !"VOID".equals(s.status()) && s.paidAmount() == 0 && row.credited() == 0 && row.withheld() == 0,
                CurrentUser.has("PAYMENT_RECORD") && open, row.credited(), row.withheld(), row.refunded(), row.refundable(),
                credits, refunds, write && !"DRAFT".equals(s.status()) && !"VOID".equals(s.status()) && row.charge() > 0,
                CurrentUser.has("PAYMENT_RECORD") && row.refundable() > 0, entryLineCount(id), CurrentUser.has("PAYMENT_RECORD") ? waitingClaim(id) : null);
    }
}
