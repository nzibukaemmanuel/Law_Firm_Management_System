package rw.lexora.clients;

import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import rw.lexora.approvals.ApprovalExecutor;
import rw.lexora.identity.security.CurrentUser;

/** Carries out an approved client deletion. The approver is whoever is deciding the request now. */
@Component
class ClientDeletionExecutor implements ApprovalExecutor {
    private final ClientDeletionService deletion;

    ClientDeletionExecutor(ClientDeletionService deletion) {
        this.deletion = deletion;
    }

    @Override
    public boolean handles(String action) {
        return action.equals("CLIENT_DELETE");
    }

    @Override
    public void execute(String action, UUID clientId, UUID requestedBy, Map<String, Object> payload) {
        deletion.delete(clientId, (String) payload.get("reason"), requestedBy, CurrentUser.require().id());
    }
}
