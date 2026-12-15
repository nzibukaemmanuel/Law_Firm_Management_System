package rw.lexora.approvals;

import java.util.Map;
import java.util.UUID;

/** Carries out an approved action. Runs in the approval's transaction; throwing leaves the request pending. */
public interface ApprovalExecutor {
    boolean handles(String action);

    /** @param requestedBy the person who asked, recorded as the actor on the resulting record */
    void execute(String action, UUID entityId, UUID requestedBy, Map<String, Object> payload);
}
