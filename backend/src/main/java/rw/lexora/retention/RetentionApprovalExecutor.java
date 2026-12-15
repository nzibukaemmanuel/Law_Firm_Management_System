package rw.lexora.retention;

import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import rw.lexora.approvals.ApprovalExecutor;
import rw.lexora.identity.security.CurrentUser;

/** Carries out an approved disposal. The approver is whoever is deciding the request now. */
@Component
class RetentionApprovalExecutor implements ApprovalExecutor {
    private final RetentionService retention;

    RetentionApprovalExecutor(RetentionService retention) {
        this.retention = retention;
    }

    @Override
    public boolean handles(String action) {
        return action.equals("DOCUMENT_DISPOSAL");
    }

    @Override
    public void execute(String action, UUID documentId, UUID requestedBy, Map<String, Object> payload) {
        retention.dispose(documentId, (String) payload.get("reason"), requestedBy, CurrentUser.require().id());
    }
}
