package rw.lexora.portal;

import java.io.IOException;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import rw.lexora.audit.AuditService;
import rw.lexora.billing.BillingDtos.PaymentRequest;
import rw.lexora.billing.InvoiceService;
import rw.lexora.common.api.ApiException;
import rw.lexora.documents.DocumentService.FileContent;
import rw.lexora.documents.DocumentStorage;
import rw.lexora.documents.FileValidator;
import rw.lexora.identity.security.CurrentUser;
import rw.lexora.notification.NotificationService;

/**
 * "I have paid": a client sends the amount, date, method, reference and a photo or PDF of the receipt. This is only a
 * claim; the invoice balance does not move until staff accept it, and accepting records the payment through the same
 * audited path as any other payment. The audit trail holds who and when, never the receipt itself.
 */
@Service
@Transactional
public class PaymentClaimService {
    static final int MAX_WAITING_PER_CLIENT = 5;
    static final Set<String> METHODS = Set.of("BANK_TRANSFER", "MOBILE_MONEY", "CASH_DEPOSIT");

    public record Claim(UUID id, UUID invoiceId, String invoiceNumber, long amount, String method, String reference, LocalDate paidOn,
                        String status, String rejectReason, Instant createdAt, String receiptName, boolean canCorrect, boolean correction) {}

    /** What staff see: the client, the invoice balance now, and a warning when the reference was already used. */
    public record StaffClaim(UUID id, UUID invoiceId, String invoiceNumber, UUID clientId, String clientName, long amount, long invoiceBalance,
                             String method, String reference, LocalDate paidOn, String status, String rejectReason, Instant createdAt,
                             String receiptName, boolean duplicateReference, String correctsReason) {}

    public record Accept(Long amount, LocalDate paidOn, String method, String reference, Boolean confirmDuplicate) {
        public Accept(Long amount, LocalDate paidOn, String method, String reference) { this(amount, paidOn, method, reference, null); }
    }

    private final JdbcTemplate jdbc;
    private final DocumentStorage storage;
    private final FileValidator validator;
    private final InvoiceService invoices;
    private final NotificationService notifications;
    private final AuditService audit;

    public PaymentClaimService(JdbcTemplate jdbc, DocumentStorage storage, FileValidator validator, InvoiceService invoices,
                               NotificationService notifications, AuditService audit) {
        this.jdbc = jdbc;
        this.storage = storage;
        this.validator = validator;
        this.invoices = invoices;
        this.notifications = notifications;
        this.audit = audit;
    }

    // ---- client side ------------------------------------------------------------------------------------

    public Claim submit(UUID clientId, UUID invoiceId, long amount, String method, String reference, LocalDate paidOn, MultipartFile receipt) {
        return create(clientId, invoiceId, amount, method, reference, paidOn, () -> validator.validate(receipt), null);
    }

    /**
     * Corrects a report the firm could not confirm and sends it again. The earlier receipt is kept unless a new one is attached.
     * A report can be corrected once; the new one points at it, so staff can see why the first was turned down.
     */
    public Claim correct(UUID clientId, UUID claimId, long amount, String method, String reference, LocalDate paidOn, MultipartFile receipt) {
        var old = jdbc.query("select invoice_id, status, storage_key, receipt_name, receipt_type from payment_claims where id = ? and client_id = ? for update",
                (rs, i) -> new String[]{rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5)}, claimId, clientId)
                .stream().findFirst().orElseThrow(() -> ApiException.notFound("Payment report"));
        if (!"REJECTED".equals(old[1])) throw ApiException.conflict("Only a payment report the firm could not confirm can be corrected");
        Integer done = jdbc.queryForObject("select count(*) from payment_claims where corrects_id = ?", Integer.class, claimId);
        if (done != null && done > 0) throw ApiException.conflict("You already sent a correction for this payment report");
        Integer newer = jdbc.queryForObject("select count(*) from payment_claims where invoice_id = ?::uuid and created_at > (select created_at from payment_claims where id = ?)", Integer.class, old[0], claimId);
        if (newer != null && newer > 0) throw ApiException.conflict("A newer payment report exists for this invoice");
        boolean newFile = receipt != null && !receipt.isEmpty();
        return create(clientId, UUID.fromString(old[0]), amount, method, reference, paidOn, () -> {
            if (newFile) return validator.validate(receipt);
            try (var in = storage.open(old[2])) {
                return new FileValidator.Validated(old[3], old[4], in.readAllBytes());
            } catch (IOException e) {
                throw ApiException.badRequest("RECEIPT_REQUIRED", "The earlier receipt could not be read. Attach it again");
            }
        }, claimId);
    }

    private Claim create(UUID clientId, UUID invoiceId, long amount, String method, String reference, LocalDate paidOn,
                         java.util.function.Supplier<FileValidator.Validated> receipt, UUID corrects) {
        String m = method == null ? "" : method.trim().toUpperCase();
        if (!METHODS.contains(m)) throw ApiException.badRequest("INVALID_METHOD", "Choose bank transfer, Mobile Money or cash deposit");
        if (amount <= 0) throw ApiException.badRequest("INVALID_AMOUNT", "Enter the amount you paid");
        if (paidOn == null || paidOn.isAfter(LocalDate.now(rw.lexora.matters.MatterService.FIRM_ZONE))) {
            throw ApiException.badRequest("INVALID_DATE", "Enter the date you paid, not a future date");
        }
        String ref = reference == null || reference.isBlank() ? null : reference.trim();
        if (ref != null && ref.length() > 100) throw ApiException.badRequest("INVALID_REFERENCE", "The reference is too long");
        var inv = jdbc.query("select status, balance, invoice_number from invoices where id = ? and client_id = ? for update",
                (rs, i) -> new Object[]{rs.getString(1), rs.getLong(2), rs.getString(3)}, invoiceId, clientId)
                .stream().findFirst().orElseThrow(() -> ApiException.notFound("Invoice"));
        if (!"ISSUED".equals(inv[0]) && !"PARTIALLY_PAID".equals(inv[0])) {
            throw ApiException.badRequest("NOT_PAYABLE", "This invoice is not waiting for payment");
        }
        if (amount > (long) inv[1]) throw ApiException.badRequest("OVER_BALANCE", "The amount is more than the balance of RWF " + inv[1]);
        Integer waiting = jdbc.queryForObject("select count(*) from payment_claims where client_id = ? and status = 'WAITING'", Integer.class, clientId);
        if (waiting != null && waiting >= MAX_WAITING_PER_CLIENT) {
            throw ApiException.badRequest("TOO_MANY_CLAIMS", "You already have " + MAX_WAITING_PER_CLIENT + " payments waiting for the firm to confirm");
        }
        var v = receipt.get();
        String key = UUID.randomUUID().toString();
        try {
            storage.store(key, v.bytes());
        } catch (IOException e) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "STORAGE_ERROR", "The receipt could not be stored");
        }
        UUID id;
        try {
            id = jdbc.queryForObject("""
                    insert into payment_claims (invoice_id, client_id, amount, method, reference, paid_on, receipt_name, receipt_type,
                                                receipt_size, receipt_sha256, storage_key, created_by, corrects_id)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) returning id
                    """, UUID.class, invoiceId, clientId, amount, m, ref, java.sql.Date.valueOf(paidOn), v.filename(), v.contentType(),
                    v.bytes().length, sha256(v.bytes()), key, CurrentUser.require().id(), corrects);
        } catch (DuplicateKeyException e) {
            removeFile(key);
            throw ApiException.conflict("A payment for this invoice is already waiting for the firm to confirm");
        }
        audit.record(corrects == null ? "PAYMENT_CLAIMED" : "PAYMENT_CLAIM_CORRECTED", "INVOICE", invoiceId.toString(),
                Map.of("claimId", id.toString(), "amount", amount, "method", m));
        tellFinance(amount, (String) inv[2], corrects != null);
        return mine(clientId).stream().filter(c -> c.id().equals(id)).findFirst().orElseThrow();
    }

    @Transactional(readOnly = true)
    public List<Claim> mine(UUID clientId) {
        return jdbc.query("""
                select c.id, c.invoice_id, i.invoice_number, c.amount, c.method, c.reference, c.paid_on, c.status, c.reject_reason, c.created_at, c.receipt_name,
                       (c.status = 'REJECTED' and not exists (select 1 from payment_claims n where n.corrects_id = c.id)
                         and not exists (select 1 from payment_claims l where l.invoice_id = c.invoice_id and l.created_at > c.created_at)
                         and i.status in ('ISSUED', 'PARTIALLY_PAID')) as can_correct,
                       c.corrects_id is not null as correction
                from payment_claims c join invoices i on i.id = c.invoice_id where c.client_id = ? order by c.created_at desc limit 100
                """, (rs, n) -> new Claim(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3), rs.getLong(4), rs.getString(5),
                        rs.getString(6), rs.getDate(7).toLocalDate(), rs.getString(8), rs.getString(9), rs.getTimestamp(10).toInstant(), rs.getString(11),
                        rs.getBoolean(12), rs.getBoolean(13)),
                clientId);
    }

    /** The client's own receipt only. */
    @Transactional(readOnly = true)
    public FileContent receiptForClient(UUID clientId, UUID claimId) {
        return open("select storage_key, receipt_name, receipt_type, receipt_size from payment_claims where id = ? and client_id = ?", claimId, clientId);
    }

    // ---- staff side -------------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<StaffClaim> queue(boolean waitingOnly) {
        return jdbc.query("""
                select c.id, c.invoice_id, i.invoice_number, c.client_id, cl.display_name, c.amount, i.balance, c.method, c.reference, c.paid_on,
                       c.status, c.reject_reason, c.created_at, c.receipt_name,
                       (c.reference is not null and (
                           exists (select 1 from payment_claims o where o.id <> c.id and o.id is distinct from c.corrects_id and lower(o.reference) = lower(c.reference))
                           or exists (select 1 from payments p where lower(p.reference) = lower(c.reference)
                                       and not exists (select 1 from payment_reversals rv where rv.payment_id = p.id)))) as dup,
                       (select o.reject_reason from payment_claims o where o.id = c.corrects_id) as corrects_reason
                from payment_claims c join invoices i on i.id = c.invoice_id join clients cl on cl.id = c.client_id
                where (? = false or c.status = 'WAITING') order by (c.status = 'WAITING') desc, c.created_at desc limit 200
                """, (rs, n) -> new StaffClaim(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3), rs.getObject(4, UUID.class),
                        rs.getString(5), rs.getLong(6), rs.getLong(7), rs.getString(8), rs.getString(9), rs.getDate(10).toLocalDate(),
                        rs.getString(11), rs.getString(12), rs.getTimestamp(13).toInstant(), rs.getString(14), rs.getBoolean(15), rs.getString(16)),
                waitingOnly);
    }

    @Transactional(readOnly = true)
    public FileContent receiptForStaff(UUID claimId) {
        return open("select storage_key, receipt_name, receipt_type, receipt_size from payment_claims where id = ?", claimId);
    }

    /**
     * Records the payment (the amount, date, method and reference may be corrected, for example for a bank fee) through the
     * normal payment path, then marks the claim accepted. Both happen or neither does.
     */
    public void accept(UUID claimId, Accept req) {
        var c = lockWaiting(claimId);
        long amount = req.amount() != null ? req.amount() : c.amount();
        LocalDate paidOn = req.paidOn() != null ? req.paidOn() : c.paidOn();
        String method = payMethod(req.method() != null && !req.method().isBlank() ? req.method().trim().toUpperCase() : c.method());
        String reference = req.reference() != null ? req.reference() : c.reference();
        invoices.recordPayment(c.invoiceId(), new PaymentRequest(amount, 0L, null, method, reference, paidOn, "claim-" + claimId, req.confirmDuplicate()));
        jdbc.update("update payment_claims set status = 'ACCEPTED', decided_by = ?, decided_at = now() where id = ?", CurrentUser.require().id(), claimId);
        invoices.keepClaimReceiptAsProof(claimId, "claim-" + claimId); // the client's receipt becomes the proof of the payment
        audit.record("PAYMENT_CLAIM_ACCEPTED", "INVOICE", c.invoiceId().toString(), Map.of("claimId", claimId.toString(), "amount", amount));
        tell(c.createdBy(), "PAYMENT_CLAIM_ACCEPTED", "The firm confirmed your payment. Thank you.");
    }

    public void reject(UUID claimId, String reason) {
        String why = reason == null ? "" : reason.trim();
        if (why.isEmpty()) throw ApiException.badRequest("REASON_REQUIRED", "Give the client a reason");
        var c = lockWaiting(claimId);
        jdbc.update("update payment_claims set status = 'REJECTED', reject_reason = ?, decided_by = ?, decided_at = now() where id = ?",
                why.length() > 500 ? why.substring(0, 500) : why, CurrentUser.require().id(), claimId);
        audit.record("PAYMENT_CLAIM_REJECTED", "INVOICE", c.invoiceId().toString(), Map.of("claimId", claimId.toString()));
        tell(c.createdBy(), "PAYMENT_CLAIM_REJECTED", "The firm could not confirm a payment you reported. See the portal for the reason.");
    }

    // ---- helpers ----------------------------------------------------------------------------------------

    private record Waiting(UUID invoiceId, long amount, LocalDate paidOn, String method, String reference, UUID createdBy) {}

    private Waiting lockWaiting(UUID claimId) {
        return jdbc.query("select invoice_id, amount, paid_on, method, reference, created_by from payment_claims where id = ? and status = 'WAITING' for update",
                (rs, n) -> new Waiting(rs.getObject(1, UUID.class), rs.getLong(2), rs.getDate(3).toLocalDate(), rs.getString(4), rs.getString(5), rs.getObject(6, UUID.class)),
                claimId).stream().findFirst().orElseThrow(() -> ApiException.conflict("This claim was already decided"));
    }

    /** The payment ledger calls a cash deposit CASH. */
    private static String payMethod(String m) { return "CASH_DEPOSIT".equals(m) ? "CASH" : m; }

    /** Everyone who may confirm a payment is told that a client says they have paid, so it does not sit unseen. */
    private void tellFinance(long amount, String invoiceNumber, boolean corrected) {
        try {
            String title = (corrected ? "A client corrected a payment report: RWF %,d on invoice %s. Please check it again and confirm or reject it."
                    : "A client reported a payment of RWF %,d on invoice %s. Please check it and confirm or reject it.").formatted(amount, invoiceNumber);
            for (UUID u : jdbc.queryForList("""
                    select distinct ur.user_id from user_roles ur join role_permissions rp on rp.role_id = ur.role_id
                    join permissions p on p.id = rp.permission_id join users u on u.id = ur.user_id
                    where p.code = 'PAYMENT_RECORD' and u.status = 'ACTIVE'
                    """, UUID.class)) {
                notifications.create(u, "PAYMENT_CLAIM_SUBMITTED", title, "/portal-requests");
            }
        } catch (RuntimeException ignored) { /* the claim stands even if the notice fails */ }
    }

    private void tell(UUID userId, String kind, String title) {
        try { notifications.create(userId, kind, title, "/portal"); } catch (RuntimeException ignored) { /* the decision stands even if the notice fails */ }
    }

    private FileContent open(String sql, Object... args) {
        var row = jdbc.query(sql, (rs, i) -> new Object[]{rs.getString(1), rs.getString(2), rs.getString(3), rs.getLong(4)}, args)
                .stream().findFirst().orElseThrow(() -> ApiException.notFound("Receipt"));
        try {
            return new FileContent((String) row[1], (String) row[2], (long) row[3], storage.open((String) row[0]));
        } catch (IOException e) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "STORAGE_ERROR", "The receipt could not be read");
        }
    }

    private void removeFile(String key) {
        try { storage.delete(key); } catch (IOException | RuntimeException ignored) { /* a leftover file is a clean-up matter */ }
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
