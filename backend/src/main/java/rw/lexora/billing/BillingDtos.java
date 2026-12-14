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

    public record InvoiceRequest(@NotNull UUID matterId, LocalDate dueDate,
            @DecimalMin("0") @DecimalMax("100") BigDecimal taxRate, @Size(max = 1000) String notes,
            List<UUID> timeEntryIds, List<UUID> expenseIds, @Valid List<ManualItem> items) {}

    public record VoidRequest(@NotBlank @Size(max = 500) String reason) {}

    public record PaymentRequest(@NotNull @Positive Long amount, @NotBlank String method, @Size(max = 100) String reference,
            @NotNull LocalDate paidOn, @NotBlank @Size(min = 8, max = 80) String idempotencyKey) {}

    public record Payment(UUID id, long amount, String method, String reference, LocalDate paidOn, String recordedBy,
            Instant recordedAt) {}

    public record Item(int lineNo, String description, BigDecimal quantity, long unitAmount, long amount) {}

    public record InvoiceSummary(UUID id, String invoiceNumber, UUID matterId, String matterReference, String clientName,
            String status, long total, long paidAmount, long balance, LocalDate issuedOn, LocalDate dueDate,
            boolean overdue) {}

    public record InvoiceDetail(InvoiceSummary summary, BigDecimal taxRate, long subtotal, long taxAmount, String notes,
            String voidReason, List<Item> items, List<Payment> payments, boolean canIssue, boolean canVoid,
            boolean canRecordPayment) {}

    public record Summary(long outstanding, long overdue, long collectedThisMonth, long draftCount, long issuedCount) {}
}
