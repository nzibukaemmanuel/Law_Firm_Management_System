package rw.lexora.billing;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import rw.lexora.approvals.ApprovalExecutor;
import rw.lexora.billing.BillingDtos.*;

/** Runs approved credit notes, refunds, payment reversals and voids, recorded as done by the person who asked. */
@Component
class BillingApprovalExecutor implements ApprovalExecutor {
    private final InvoiceService invoices;

    BillingApprovalExecutor(InvoiceService invoices) {
        this.invoices = invoices;
    }

    @Override
    public boolean handles(String action) {
        return action.equals("CREDIT_NOTE") || action.equals("REFUND") || action.equals("INVOICE_VOID") || action.equals("PAYMENT_REVERSAL");
    }

    @Override
    public void execute(String action, UUID invoiceId, UUID requestedBy, Map<String, Object> p) {
        switch (action) {
            case "CREDIT_NOTE" -> invoices.applyCreditNote(invoiceId,
                    new CreditNoteRequest(((Number) p.get("amount")).longValue(), (String) p.get("reason")), requestedBy);
            case "REFUND" -> invoices.applyRefund(invoiceId, new RefundRequest(((Number) p.get("amount")).longValue(),
                    (String) p.get("method"), (String) p.get("reference"), LocalDate.parse((String) p.get("refundedOn")),
                    (String) p.get("reason"), (String) p.get("idempotencyKey")), requestedBy);
            case "PAYMENT_REVERSAL" -> invoices.applyPaymentReversal(invoiceId, UUID.fromString((String) p.get("paymentId")), (String) p.get("reason"), requestedBy);
            case "INVOICE_VOID" -> invoices.applyVoid(invoiceId, new VoidRequest((String) p.get("reason")));
            default -> throw new IllegalArgumentException(action);
        }
    }
}
