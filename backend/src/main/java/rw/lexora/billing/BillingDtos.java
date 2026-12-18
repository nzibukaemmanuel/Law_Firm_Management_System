package rw.lexora.billing;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class BillingDtos {
    private BillingDtos() {}

    public record TimeEntryRequest(@NotNull UUID matterId, @NotNull LocalDate workDate,
            @NotNull @DecimalMin("0.01") @DecimalMax("24") BigDecimal hours, @NotNull @PositiveOrZero Long hourlyRate,
            boolean billable, @NotBlank @Size(max = 500) String description) {}

    public record TimeEntry(UUID id, UUID matterId, String matterReference, UUID userId, String userName,
            LocalDate workDate, BigDecimal hours, long hourlyRate, long amount, boolean billable, String description,
            UUID invoiceId) {}

    public record ExpenseRequest(UUID matterId, @NotNull LocalDate incurredOn, @NotNull @Positive Long amount,
            @NotBlank @Size(max = 500) String description, boolean billable) {}

    public record Expense(UUID id, UUID matterId, String matterReference, LocalDate incurredOn, long amount,
            String description, boolean billable, UUID invoiceId) {}

    public record ManualItem(@NotBlank @Size(max = 500) String description, @NotNull @DecimalMin("0.01") BigDecimal quantity,
            @NotNull @PositiveOrZero Long unitAmount) {}

    /** The invoice belongs to a client. Give the client, a matter of that client, or both; the matter is optional. */
    public record InvoiceRequest(UUID clientId, UUID matterId, LocalDate dueDate,
            @DecimalMin("0") @DecimalMax("100") BigDecimal taxRate, @Size(max = 1000) String notes,
            List<UUID> timeEntryIds, List<UUID> expenseIds, @Valid List<ManualItem> items) {}

    public record VoidRequest(@NotBlank @Size(max = 500) String reason) {}

    /** Why a payment is being reversed (a wrong amount, date, invoice or a payment that never arrived). */
    public record ReversalRequest(@NotBlank @Size(max = 500) String reason) {}

    /** amount is cash received; withheldAmount is tax the client held back (needs the certificate number). Either may be zero, not both. */
    public record PaymentRequest(@NotNull @PositiveOrZero Long amount, @PositiveOrZero Long withheldAmount,
            @Size(max = 100) String whtCertificate, @NotBlank String method, @Size(max = 100) String reference,
            @NotNull LocalDate paidOn, @NotBlank @Size(min = 8, max = 80) String idempotencyKey,
            /** True when the person has seen the duplicate-reference warning and confirms the payment is genuinely separate. */
            Boolean confirmDuplicate,
            /** True when the person wants anything above the invoice balance kept in the client trust account instead of being refused. */
            Boolean excessToTrust) {
        public PaymentRequest(Long amount, Long withheldAmount, String whtCertificate, String method, String reference,
                              LocalDate paidOn, String idempotencyKey) {
            this(amount, withheldAmount, whtCertificate, method, reference, paidOn, idempotencyKey, null, null);
        }
        public PaymentRequest(Long amount, Long withheldAmount, String whtCertificate, String method, String reference,
                              LocalDate paidOn, String idempotencyKey, Boolean confirmDuplicate) {
            this(amount, withheldAmount, whtCertificate, method, reference, paidOn, idempotencyKey, confirmDuplicate, null);
        }
    }

    public record CreditNoteRequest(@NotNull @Positive Long amount, @NotBlank @Size(max = 500) String reason) {}

    public record RefundRequest(@NotNull @Positive Long amount, @NotBlank String method, @Size(max = 100) String reference,
            @NotNull LocalDate refundedOn, @NotBlank @Size(max = 500) String reason,
            @NotBlank @Size(min = 8, max = 80) String idempotencyKey) {}

    public record CreditNote(UUID id, String creditNumber, long amount, String reason, String createdBy, Instant createdAt) {}

    public record Refund(UUID id, long amount, String method, String reference, LocalDate refundedOn, String reason,
            String recordedBy, Instant recordedAt) {}

    public record Payment(UUID id, long amount, long withheldAmount, String whtCertificate, String method, String reference, LocalDate paidOn, String recordedBy,
            Instant recordedAt, boolean reversed, String reversalReason, Instant reversedAt, String receiptNumber,
            long excessToTrust, int splitCount, List<Proof> proofs) {}

    /** One part of a split payment: how much of the money goes to which invoice. */
    public record Allocation(@NotNull UUID invoiceId, @NotNull @Positive Long amount, @PositiveOrZero Long withheldAmount, @Size(max = 100) String whtCertificate) {}

    /** One payment from a client shared over several of their invoices (at most 20). All parts succeed or none is recorded. */
    public record SplitPaymentRequest(@NotEmpty @Size(max = 20) List<@Valid Allocation> allocations, @NotBlank String method, @Size(max = 100) String reference,
            @NotNull LocalDate paidOn, @NotBlank @Size(min = 8, max = 60) String idempotencyKey, Boolean confirmDuplicate) {}

    public record SplitApplied(UUID invoiceId, String invoiceNumber, long amount, long withheld, String status, long balance) {}

    public record SplitResult(UUID group, long total, List<SplitApplied> applied) {}

    /** An invoice of one client that still has a balance to pay. */
    public record OpenInvoice(UUID id, String invoiceNumber, String matterReference, LocalDate dueDate, long balance, boolean overdue) {}

    /** A file kept as proof of a payment (a bank slip, a Mobile Money screenshot). */
    public record Proof(UUID id, String filename, long sizeBytes, String uploadedBy, Instant uploadedAt) {}

    public record Item(int lineNo, String description, BigDecimal quantity, long unitAmount, long amount) {}

    public record InvoiceSummary(UUID id, String invoiceNumber, UUID matterId, String matterReference, String clientName,
            String status, long total, long paidAmount, long balance, LocalDate issuedOn, LocalDate dueDate,
            boolean overdue, UUID clientId) {}

    public record InvoiceDetail(InvoiceSummary summary, BigDecimal taxRate, long subtotal, long taxAmount, String notes,
            String voidReason, List<Item> items, List<Payment> payments, boolean canIssue, boolean canVoid,
            boolean canRecordPayment, long creditedAmount, long withheldAmount, long refundedAmount, long refundableAmount,
            /** entryLineCount: the first lines come from time and expenses billed through this invoice; they are fixed, the rest are manual. */
            List<CreditNote> creditNotes, List<Refund> refunds, boolean canCredit, boolean canRefund, int entryLineCount,
            /** The payment the client says they made and the firm has not yet confirmed (at most one per invoice), or null. */
            WaitingClaim waitingClaim) {}

    public record WaitingClaim(UUID id, long amount, String method, String reference, LocalDate paidOn, java.time.Instant reportedAt) {}

    /** Exactly one is set: the invoice when the action ran, or the approval request when it now awaits a second person. */
    public record Outcome(InvoiceDetail invoice, rw.lexora.approvals.ApprovalService.Request approval) {}

    /** collectedThisMonth is cash received less refunds; withheld and credited settle invoices without cash, so they are listed apart. */
    public record Summary(long outstanding, long overdue, long collectedThisMonth, long draftCount, long issuedCount,
                          long withheldThisMonth, long creditedThisMonth) {}
}
