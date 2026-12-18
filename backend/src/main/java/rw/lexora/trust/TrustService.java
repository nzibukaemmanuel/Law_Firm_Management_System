package rw.lexora.trust;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.sql.Date;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.approvals.ApprovalService;
import rw.lexora.audit.AuditService;
import rw.lexora.billing.InvoiceService;
import rw.lexora.common.api.ApiException;
import rw.lexora.identity.security.CurrentUser;
import rw.lexora.matters.MatterService;

/**
 * Client trust money: one ledger per client. Deposits are recorded straight away; withdrawals, payments of invoices
 * from trust and reversals wait for a second person (see ApprovalService). Entries are never edited, a client's balance
 * can never go below zero, and the ledger moves no money: it records what the firm holds and what happened to it.
 */
@Service
@Transactional
public class TrustService {
    static final Set<String> METHODS = Set.of("CASH", "BANK_TRANSFER", "MOBILE_MONEY", "CARD", "CHEQUE");

    public record Account(UUID clientId, String clientName, long balance, LocalDate lastEntry) {}

    public record Entry(UUID id, UUID clientId, String clientName, UUID matterId, String kind, long signedAmount, String method,
                        String reference, String description, LocalDate entryDate, UUID invoiceId, String invoiceNumber,
                        UUID reversesId, boolean reversed, String recordedBy, Instant createdAt, boolean canReverse) {}

    public record OpenInvoice(UUID id, String invoiceNumber, String matterReference, long balance) {}

    public record Reconciliation(UUID id, LocalDate periodEnd, long bankBalance, long ledgerTotal, long difference,
                                 String notes, String recordedBy, Instant createdAt) {}

    public record Summary(long totalHeld, long clientsWithFunds, Reconciliation lastReconciliation) {}

    /** Exactly one is set: the entry when it was recorded, or the approval request when it now waits for a second person. */
    public record Result(Entry entry, ApprovalService.Request approval) {}

    public record DepositRequest(@NotNull UUID clientId, UUID matterId, @NotNull @Positive Long amount, @NotBlank String method,
                                 @Size(max = 100) String reference, @NotNull LocalDate entryDate,
                                 @NotBlank @Size(max = 500) String description, @NotBlank @Size(min = 8, max = 80) String idempotencyKey) {}

    public record WithdrawalRequest(@NotNull UUID clientId, UUID matterId, @NotNull @Positive Long amount, @NotBlank String method,
                                    @Size(max = 100) String reference, @NotNull LocalDate entryDate,
                                    @NotBlank @Size(max = 500) String description, @NotBlank @Size(min = 8, max = 80) String idempotencyKey) {}

    public record InvoiceTransferRequest(@NotNull UUID clientId, @NotNull UUID invoiceId, @NotNull @Positive Long amount,
                                         @NotBlank @Size(min = 8, max = 80) String idempotencyKey) {}

    public record ReverseRequest(@NotBlank @Size(max = 500) String reason) {}

    public record ReconciliationRequest(@NotNull LocalDate periodEnd, @NotNull @PositiveOrZero Long bankBalance,
                                        @Size(max = 1000) String notes) {}

    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final ApprovalService approvals;
    private final InvoiceService invoices;

    public TrustService(JdbcTemplate jdbc, AuditService audit, ApprovalService approvals, InvoiceService invoices) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.approvals = approvals;
        this.invoices = invoices;
    }

    // ---- reads ------------------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<Account> accounts() {
        return jdbc.query("""
                select a.client_id, %s, a.balance, (select max(e.entry_date) from trust_entries e where e.client_id = a.client_id)
                from trust_accounts a join clients c on c.id = a.client_id order by a.balance desc, 2
                """.formatted(CLIENT_NAME), (rs, i) -> new Account(rs.getObject(1, UUID.class), rs.getString(2), rs.getLong(3),
                rs.getDate(4) == null ? null : rs.getDate(4).toLocalDate()));
    }

    @Transactional(readOnly = true)
    public List<Entry> entries(UUID clientId) {
        boolean canReverse = CurrentUser.has("TRUST_WRITE");
        return jdbc.query("""
                select e.id, e.client_id, %s, e.matter_id, e.kind, e.signed_amount, e.method, e.reference, e.description,
                       e.entry_date, e.invoice_id, i.invoice_number, e.reverses_id,
                       exists (select 1 from trust_entries r where r.reverses_id = e.id), u.full_name, e.created_at
                from trust_entries e join clients c on c.id = e.client_id join users u on u.id = e.recorded_by
                left join invoices i on i.id = e.invoice_id where e.client_id = ?
                order by e.entry_date desc, e.created_at desc limit 500
                """.formatted(CLIENT_NAME), (rs, n) -> {
            String kind = rs.getString(5);
            boolean reversed = rs.getBoolean(14);
            return new Entry(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3), rs.getObject(4, UUID.class), kind,
                    rs.getLong(6), rs.getString(7), rs.getString(8), rs.getString(9), rs.getDate(10).toLocalDate(),
                    rs.getObject(11, UUID.class), rs.getString(12), rs.getObject(13, UUID.class), reversed, rs.getString(15),
                    rs.getTimestamp(16).toInstant(), canReverse && !reversed && (kind.equals("DEPOSIT") || kind.equals("WITHDRAWAL")));
        }, clientId);
    }

    /** Issued invoices of this client that still have a balance: what trust money can be used to pay. */
    @Transactional(readOnly = true)
    public List<OpenInvoice> openInvoices(UUID clientId) {
        return jdbc.query("""
                select i.id, i.invoice_number, coalesce(m.reference, '-'), i.balance from invoices i left join matters m on m.id = i.matter_id
                where i.client_id = ? and i.status in ('ISSUED','PARTIALLY_PAID') and i.balance > 0 order by i.issued_on, i.invoice_number
                """, (rs, n) -> new OpenInvoice(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getLong(4)), clientId);
    }

    @Transactional(readOnly = true)
    public Summary summary() {
        long[] t = jdbc.queryForObject("select coalesce(sum(balance), 0), count(*) filter (where balance > 0) from trust_accounts",
                (rs, i) -> new long[] {rs.getLong(1), rs.getLong(2)});
        List<Reconciliation> last = reconciliations();
        return new Summary(t[0], t[1], last.isEmpty() ? null : last.get(0));
    }

    private static final String CLIENT_NAME = "coalesce(c.company_name, trim(coalesce(c.first_name,'') || ' ' || coalesce(c.last_name,'')))";

    // ---- the one place that changes a balance ---------------------------------------------------------------

    /** Appends an entry and moves the client's balance under a row lock. Returns the entry id; refuses an overdrawn ledger. */
    private UUID post(UUID clientId, UUID matterId, String kind, long signed, String method, String reference, String description,
                      LocalDate date, UUID invoiceId, UUID reversesId, String key, UUID actor) {
        if (date.isAfter(LocalDate.now(MatterService.FIRM_ZONE))) throw ApiException.badRequest("FUTURE_DATE", "The date cannot be in the future");
        if (method != null && !METHODS.contains(method)) throw ApiException.badRequest("INVALID_METHOD", "Unknown method");
        if (jdbc.queryForObject("select count(*) from clients where id = ?", Integer.class, clientId) == 0) throw ApiException.notFound("Client");
        if (matterId != null && jdbc.queryForObject("select count(*) from matters where id = ? and client_id = ?", Integer.class, matterId, clientId) == 0) {
            throw ApiException.badRequest("MATTER_NOT_CLIENTS", "That matter does not belong to this client");
        }
        jdbc.update("insert into trust_accounts (client_id) values (?) on conflict do nothing", clientId);
        long balance = jdbc.queryForObject("select balance from trust_accounts where client_id = ? for update", Long.class, clientId);
        if (balance + signed < 0) {
            throw new ApiException(HttpStatus.CONFLICT, "INSUFFICIENT_TRUST_FUNDS", "Only RWF " + balance + " is held for this client");
        }
        UUID id = jdbc.queryForObject("""
                insert into trust_entries (client_id, matter_id, kind, signed_amount, method, reference, description, entry_date,
                                           invoice_id, reverses_id, idempotency_key, recorded_by)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) returning id
                """, UUID.class, clientId, matterId, kind, signed, method, reference == null || reference.isBlank() ? null : reference.trim(),
                description.trim(), Date.valueOf(date), invoiceId, reversesId, key, actor);
        jdbc.update("update trust_accounts set balance = balance + ?, updated_at = now() where client_id = ?", signed, clientId);
        audit.record("TRUST_" + kind + "_RECORDED", "TRUST_ENTRY", id.toString(), Map.of("clientId", clientId.toString(), "amount", signed));
        return id;
    }

    private Entry entry(UUID id) {
        UUID client = jdbc.queryForObject("select client_id from trust_entries where id = ?", UUID.class, id);
        return entries(client).stream().filter(e -> e.id().equals(id)).findFirst().orElseThrow();
    }

    // ---- deposits (recorded at once) ------------------------------------------------------------------------

    public Entry deposit(DepositRequest req) {
        var existing = jdbc.query("select id, client_id, signed_amount from trust_entries where idempotency_key = ?",
                (rs, i) -> new Object[] {rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getLong(3)}, req.idempotencyKey());
        if (!existing.isEmpty()) {
            if (existing.get(0)[1].equals(req.clientId()) && (long) existing.get(0)[2] == req.amount()) return entry((UUID) existing.get(0)[0]); // safe retry
            throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED", "This key was used for a different entry");
        }
        UUID id = post(req.clientId(), req.matterId(), "DEPOSIT", req.amount(), req.method().toUpperCase(), req.reference(),
                req.description(), req.entryDate(), null, null, req.idempotencyKey(), CurrentUser.require().id());
        return entry(id);
    }

    // ---- monthly reconciliation -----------------------------------------------------------------------------

    /**
     * Compares the bank statement balance with the total of every client ledger as at the same date. A difference
     * is recorded, not hidden: the accountant explains it in the notes and the next reconciliation shows whether it cleared.
     */
    public Reconciliation reconcile(ReconciliationRequest req) {
        if (req.periodEnd().isAfter(LocalDate.now(MatterService.FIRM_ZONE))) throw ApiException.badRequest("FUTURE_DATE", "The date cannot be in the future");
        long ledger = jdbc.queryForObject("select coalesce(sum(signed_amount), 0) from trust_entries where entry_date <= ?", Long.class,
                Date.valueOf(req.periodEnd()));
        long difference = req.bankBalance() - ledger;
        UUID id = jdbc.queryForObject("""
                insert into trust_reconciliations (period_end, bank_balance, ledger_total, difference, notes, recorded_by)
                values (?, ?, ?, ?, ?, ?) returning id""", UUID.class, Date.valueOf(req.periodEnd()), req.bankBalance(), ledger, difference,
                req.notes() == null || req.notes().isBlank() ? null : req.notes().trim(), CurrentUser.require().id());
        audit.record("TRUST_RECONCILED", "TRUST_RECONCILIATION", id.toString(), Map.of("difference", difference));
        return reconciliations().stream().filter(r -> r.id().equals(id)).findFirst().orElseThrow();
    }

    @Transactional(readOnly = true)
    public List<Reconciliation> reconciliations() {
        return jdbc.query("""
                select r.id, r.period_end, r.bank_balance, r.ledger_total, r.difference, r.notes, u.full_name, r.created_at
                from trust_reconciliations r join users u on u.id = r.recorded_by
                order by r.period_end desc, r.created_at desc limit 60
                """, (rs, i) -> new Reconciliation(rs.getObject(1, UUID.class), rs.getDate(2).toLocalDate(), rs.getLong(3), rs.getLong(4),
                rs.getLong(5), rs.getString(6), rs.getString(7), rs.getTimestamp(8).toInstant()));
    }

    // ---- withdrawals (need a second person) -----------------------------------------------------------------

    public Result withdraw(WithdrawalRequest req) {
        String method = req.method().toUpperCase();
        if (!METHODS.contains(method)) throw ApiException.badRequest("INVALID_METHOD", "Unknown method");
        requireFunds(req.clientId(), req.amount());
        if (!approvals.required()) return new Result(applyWithdrawal(req, CurrentUser.require().id()), null);
        Map<String, Object> p = new java.util.LinkedHashMap<>();
        p.put("clientId", req.clientId().toString());
        p.put("matterId", req.matterId() == null ? null : req.matterId().toString());
        p.put("amount", req.amount());
        p.put("method", method);
        p.put("reference", req.reference());
        p.put("entryDate", req.entryDate().toString());
        p.put("description", req.description().trim());
        p.put("idempotencyKey", req.idempotencyKey());
        return new Result(null, approvals.submit("TRUST_WITHDRAWAL", "TRUST_ACCOUNT", req.clientId(), clientName(req.clientId()),
                "Trust withdrawal of RWF " + req.amount() + " for " + clientName(req.clientId()) + ": " + req.description().trim(), p));
    }

    Entry applyWithdrawal(WithdrawalRequest req, UUID actor) {
        UUID id = post(req.clientId(), req.matterId(), "WITHDRAWAL", -req.amount(), req.method().toUpperCase(), req.reference(),
                req.description(), req.entryDate(), null, null, req.idempotencyKey(), actor);
        return entry(id);
    }

    private void requireFunds(UUID clientId, long amount) {
        long held = jdbc.query("select balance from trust_accounts where client_id = ?", (rs, i) -> rs.getLong(1), clientId)
                .stream().findFirst().orElse(0L);
        if (amount > held) throw new ApiException(HttpStatus.CONFLICT, "INSUFFICIENT_TRUST_FUNDS", "Only RWF " + held + " is held for this client");
    }

    private String clientName(UUID clientId) {
        return jdbc.query("select " + CLIENT_NAME + " from clients c where c.id = ?", (rs, i) -> rs.getString(1), clientId)
                .stream().findFirst().orElseThrow(() -> ApiException.notFound("Client"));
    }

    // ---- paying an invoice from trust (need a second person) ------------------------------------------------

    public Result payInvoice(InvoiceTransferRequest req) {
        requireFunds(req.clientId(), req.amount());
        checkInvoice(req);
        if (!approvals.required()) return new Result(applyInvoiceTransfer(req, CurrentUser.require().id()), null);
        String number = jdbc.queryForObject("select coalesce(invoice_number, 'draft') from invoices where id = ?", String.class, req.invoiceId());
        return new Result(null, approvals.submit("TRUST_TRANSFER", "TRUST_ACCOUNT", req.clientId(), clientName(req.clientId()),
                "Pay RWF " + req.amount() + " of invoice " + number + " from " + clientName(req.clientId()) + "'s trust money",
                Map.of("clientId", req.clientId().toString(), "invoiceId", req.invoiceId().toString(), "amount", req.amount(),
                        "idempotencyKey", req.idempotencyKey())));
    }

    /** The invoice must be this client's, open, and the transfer no more than what is still owed on it. */
    private void checkInvoice(InvoiceTransferRequest req) {
        var inv = jdbc.query("select client_id, status, balance from invoices where id = ?",
                (rs, i) -> new Object[] {rs.getObject(1, UUID.class), rs.getString(2), rs.getLong(3)}, req.invoiceId());
        if (inv.isEmpty()) throw ApiException.notFound("Invoice");
        if (!inv.get(0)[0].equals(req.clientId())) throw ApiException.badRequest("INVOICE_NOT_CLIENTS", "That invoice belongs to a different client");
        String status = (String) inv.get(0)[1];
        if (!status.equals("ISSUED") && !status.equals("PARTIALLY_PAID")) {
            throw new ApiException(HttpStatus.CONFLICT, "INVOICE_NOT_OPEN", "Only an issued invoice with a balance can be paid");
        }
        if (req.amount() > (long) inv.get(0)[2]) {
            throw new ApiException(HttpStatus.CONFLICT, "OVERPAYMENT", "The transfer exceeds the invoice balance of " + inv.get(0)[2]);
        }
    }

    Entry applyInvoiceTransfer(InvoiceTransferRequest req, UUID actor) {
        checkInvoice(req);
        String number = jdbc.queryForObject("select invoice_number from invoices where id = ?", String.class, req.invoiceId());
        UUID id = post(req.clientId(), null, "INVOICE_TRANSFER", -req.amount(), null, number, "Paid invoice " + number + " from trust",
                LocalDate.now(MatterService.FIRM_ZONE), req.invoiceId(), null, req.idempotencyKey(), actor);
        invoices.applyTrustPayment(req.invoiceId(), req.amount(), "trust-" + id, actor);
        return entry(id);
    }

    // ---- reversals (need a second person) -------------------------------------------------------------------

    /** Corrects a deposit or withdrawal with an opposite entry. Nothing is edited or deleted. */
    public Result reverse(UUID entryId, ReverseRequest req) {
        checkReversible(entryId);
        if (!approvals.required()) return new Result(applyReversal(entryId, req, CurrentUser.require().id()), null);
        var e = jdbc.queryForObject("select client_id, kind, signed_amount from trust_entries where id = ?",
                (rs, i) -> new Object[] {rs.getObject(1, UUID.class), rs.getString(2), rs.getLong(3)}, entryId);
        return new Result(null, approvals.submit("TRUST_REVERSAL", "TRUST_ENTRY", entryId, clientName((UUID) e[0]),
                "Reverse the trust " + ((String) e[1]).toLowerCase() + " of RWF " + Math.abs((long) e[2]) + " for " + clientName((UUID) e[0])
                        + ": " + req.reason().trim(), Map.of("reason", req.reason().trim())));
    }

    private void checkReversible(UUID entryId) {
        var e = jdbc.query("select kind from trust_entries where id = ?", (rs, i) -> rs.getString(1), entryId);
        if (e.isEmpty()) throw ApiException.notFound("Trust entry");
        if (!e.get(0).equals("DEPOSIT") && !e.get(0).equals("WITHDRAWAL")) {
            throw new ApiException(HttpStatus.CONFLICT, "NOT_REVERSIBLE", "Only a deposit or a withdrawal can be reversed; refund an invoice payment on the invoice");
        }
        if (jdbc.queryForObject("select count(*) from trust_entries where reverses_id = ?", Integer.class, entryId) > 0) {
            throw new ApiException(HttpStatus.CONFLICT, "ALREADY_REVERSED", "This entry has already been reversed");
        }
    }

    Entry applyReversal(UUID entryId, ReverseRequest req, UUID actor) {
        checkReversible(entryId);
        var e = jdbc.queryForObject("select client_id, matter_id, signed_amount, method from trust_entries where id = ?",
                (rs, i) -> new Object[] {rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getLong(3), rs.getString(4)}, entryId);
        UUID id = post((UUID) e[0], (UUID) e[1], "REVERSAL", -(long) e[2], (String) e[3], null, "Reversal: " + req.reason().trim(),
                LocalDate.now(MatterService.FIRM_ZONE), null, entryId, null, actor);
        return entry(id);
    }
}
