package rw.lexora.matters;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.audit.AuditService;
import rw.lexora.common.api.ApiException;
import rw.lexora.identity.security.CurrentUser;
import rw.lexora.matters.MatterDtos.LawyerRef;
import rw.lexora.matters.MatterDtos.LawyersRequest;
import rw.lexora.matters.MatterRepositories.MatterAssignmentRepository;

/** Lead and supporting lawyer assignment; the assignment IS the record-level access grant for a matter. */
@Service
@Transactional
public class MatterLawyerService {
    private final MatterAssignmentRepository assignments;
    private final MatterAccessService access;
    private final MatterLookups lookups;
    private final MatterTimelineService names;
    private final AuditService audit;

    public MatterLawyerService(MatterAssignmentRepository assignments, MatterAccessService access,
                               MatterLookups lookups, MatterTimelineService names, AuditService audit) {
        this.assignments = assignments;
        this.access = access;
        this.lookups = lookups;
        this.names = names;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<LawyerRef> lawyersOf(UUID matterId) {
        Map<UUID, String> users = names.userNames();
        return assignments.findByMatterId(matterId).stream()
                .sorted(Comparator.comparing(MatterAssignment::getRole))
                .map(a -> new LawyerRef(a.getUserId(), users.getOrDefault(a.getUserId(), "Unknown"), a.getRole()))
                .toList();
    }

    /** Removes the lead from the supporting list and drops nulls and duplicates. */
    List<UUID> distinctSupporting(List<UUID> ids, UUID lead) {
        if (ids == null) return List.of();
        return ids.stream().filter(Objects::nonNull).filter(u -> !u.equals(lead)).distinct().toList();
    }

    /** Lead must be able to write matters, supporting lawyers must be able to read them. */
    void validate(UUID lead, List<UUID> supporting) {
        lookups.requireEligible(lead, "MATTER_WRITE", "lead lawyer");
        supporting.forEach(u -> lookups.requireEligible(u, "MATTER_READ", "supporting lawyer"));
    }

    void assignInitial(UUID matterId, UUID lead, List<UUID> supporting, UUID by) {
        assign(matterId, lead, AssignmentRole.LEAD, by);
        supporting.forEach(u -> assign(matterId, u, AssignmentRole.SUPPORTING, by));
    }

    public void replace(UUID matterId, LawyersRequest req) {
        if (!access.canAssign(matterId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "You may not change this matter's lawyers");
        }
        List<UUID> supporting = distinctSupporting(req.supportingUserIds(), req.leadUserId());
        validate(req.leadUserId(), supporting);
        assignments.deleteByMatterId(matterId);
        assignments.flush();
        assignInitial(matterId, req.leadUserId(), supporting, CurrentUser.require().id());
        audit.record("MATTER_LAWYERS_CHANGED", "MATTER", matterId.toString(),
                Map.of("lead", req.leadUserId().toString(), "supportingCount", supporting.size()));
    }

    private void assign(UUID matterId, UUID userId, AssignmentRole role, UUID by) {
        MatterAssignment a = new MatterAssignment();
        a.setMatterId(matterId);
        a.setUserId(userId);
        a.setRole(role);
        a.setAssignedBy(by);
        assignments.save(a);
    }
}
