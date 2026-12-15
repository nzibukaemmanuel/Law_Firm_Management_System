package rw.lexora.portal;

import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import rw.lexora.approvals.ApprovalExecutor;
import rw.lexora.identity.security.CurrentUser;

/** Carries out an approved portal login erasure. The approver is whoever is deciding the request now. */
@Component
class PortalLoginErasureExecutor implements ApprovalExecutor {
    private final PortalLoginErasureService erasure;

    PortalLoginErasureExecutor(PortalLoginErasureService erasure) {
        this.erasure = erasure;
    }

    @Override
    public boolean handles(String action) {
        return action.equals("PORTAL_ERASE");
    }

    @Override
    public void execute(String action, UUID userId, UUID requestedBy, Map<String, Object> payload) {
        erasure.erase(UUID.fromString((String) payload.get("clientId")), userId, (String) payload.get("reason"),
                requestedBy, CurrentUser.require().id());
    }
}
