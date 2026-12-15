package rw.lexora.trust;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import rw.lexora.approvals.ApprovalExecutor;
import rw.lexora.trust.TrustService.*;

/** Carries out approved trust withdrawals, invoice payments and reversals, recorded as done by the person who asked. */
@Component
class TrustApprovalExecutor implements ApprovalExecutor {
    private final TrustService trust;

    TrustApprovalExecutor(TrustService trust) {
        this.trust = trust;
    }

    @Override
    public boolean handles(String action) {
        return action.equals("TRUST_WITHDRAWAL") || action.equals("TRUST_TRANSFER") || action.equals("TRUST_REVERSAL");
    }

    @Override
    public void execute(String action, UUID entityId, UUID requestedBy, Map<String, Object> p) {
        switch (action) {
            case "TRUST_WITHDRAWAL" -> trust.applyWithdrawal(new WithdrawalRequest(UUID.fromString((String) p.get("clientId")),
                    p.get("matterId") == null ? null : UUID.fromString((String) p.get("matterId")), ((Number) p.get("amount")).longValue(),
                    (String) p.get("method"), (String) p.get("reference"), LocalDate.parse((String) p.get("entryDate")),
                    (String) p.get("description"), (String) p.get("idempotencyKey")), requestedBy);
            case "TRUST_TRANSFER" -> trust.applyInvoiceTransfer(new InvoiceTransferRequest(UUID.fromString((String) p.get("clientId")),
                    UUID.fromString((String) p.get("invoiceId")), ((Number) p.get("amount")).longValue(),
                    (String) p.get("idempotencyKey")), requestedBy);
            case "TRUST_REVERSAL" -> trust.applyReversal(entityId, new ReverseRequest((String) p.get("reason")), requestedBy);
            default -> throw new IllegalArgumentException(action);
        }
    }
}
