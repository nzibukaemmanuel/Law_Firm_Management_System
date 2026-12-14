package rw.lexora.matters;

import java.util.UUID;
import org.springframework.stereotype.Service;
import rw.lexora.common.api.ApiException;
import rw.lexora.identity.security.CurrentUser;
import rw.lexora.matters.MatterRepositories.MatterAssignmentRepository;
import rw.lexora.matters.MatterRepositories.MatterRepository;

/**
 * Single source of truth for record-level access to matters (broken-access-control / IDOR defence).
 * <ul>
 *   <li>read: MATTER_READ_ALL, or MATTER_READ and assigned to the matter</li>
 *   <li>write: MATTER_WRITE and assigned to the matter, or MATTER_WRITE together with MATTER_WRITE_ALL</li>
 *   <li>assign lawyers: MATTER_ASSIGN, or being the lead lawyer</li>
 * </ul>
 * Matters the user may not see are reported as "not found" so their existence is not disclosed.
 */
@Service
public class MatterAccessService {
    private final MatterRepository matters;
    private final MatterAssignmentRepository assignments;

    public MatterAccessService(MatterRepository matters, MatterAssignmentRepository assignments) {
        this.matters = matters;
        this.assignments = assignments;
    }

    public boolean canReadAll() { return CurrentUser.has("MATTER_READ_ALL"); }

    public boolean canRead(UUID matterId) {
        if (canReadAll()) return true;
        return CurrentUser.has("MATTER_READ") && assignments.existsByMatterIdAndUserId(matterId, CurrentUser.require().id());
    }

    public boolean canWrite(UUID matterId) {
        if (CurrentUser.has("MATTER_WRITE") && CurrentUser.has("MATTER_WRITE_ALL")) return true;
        return CurrentUser.has("MATTER_WRITE") && assignments.existsByMatterIdAndUserId(matterId, CurrentUser.require().id());
    }

    public boolean isLead(UUID matterId) {
        return assignments.existsByMatterIdAndUserIdAndRole(matterId, CurrentUser.require().id(), AssignmentRole.LEAD);
    }

    public boolean canAssign(UUID matterId) {
        return CurrentUser.has("MATTER_ASSIGN") || isLead(matterId);
    }

    public Matter requireReadable(UUID matterId) {
        Matter m = matters.findById(matterId).orElseThrow(() -> ApiException.notFound("Matter"));
        if (!canRead(matterId)) throw ApiException.notFound("Matter");
        return m;
    }

    public Matter requireWritable(UUID matterId) {
        Matter m = requireReadable(matterId);
        if (!canWrite(matterId)) {
            throw new ApiException(org.springframework.http.HttpStatus.FORBIDDEN, "FORBIDDEN",
                    "You are not assigned to this matter");
        }
        return m;
    }
}