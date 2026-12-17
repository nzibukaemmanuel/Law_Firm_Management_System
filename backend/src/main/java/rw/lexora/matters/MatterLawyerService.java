package rw.lexora.matters;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.audit.AuditService;
import rw.lexora.common.api.ApiException;
import rw.lexora.identity.security.CurrentUser;
import rw.lexora.matters.MatterDtos.LawyerRef;
import rw.lexora.matters.MatterDtos.LawyersRequest;
import rw.lexora.matters.MatterRepositories.MatterAssignmentRepository;
import rw.lexora.notification.NotificationService;

/** Lead and supporting lawyer assignment; the assignment IS the record-level access grant for a matter. */
@Service
@Transactional
public class MatterLawyerService {
    private final MatterAssignmentRepository assignments;
    private final MatterAccessService access;
    private final MatterLookups lookups;
    private final MatterTimelineService names;
    private final AuditService audit;
    private final JdbcTemplate jdbc;
    private final NotificationService notifications;

    public MatterLawyerService(MatterAssignmentRepository assignments, MatterAccessService access,
                               MatterLookups lookups, MatterTimelineService names, AuditService audit,
                               JdbcTemplate jdbc, NotificationService notifications) {
        this.jdbc = jdbc;
        this.notifications = notifications;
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
        Set<UUID> before = new HashSet<>();
        assignments.findByMatterId(matterId).forEach(a -> before.add(a.getUserId()));
        assignments.deleteByMatterId(matterId);
        assignments.flush();
        assignInitial(matterId, req.leadUserId(), supporting, CurrentUser.require().id());
        Set<UUID> after = new HashSet<>(supporting);
        after.add(req.leadUserId());
        Set<UUID> removed = new HashSet<>(before);
        removed.removeAll(after);
        int moved = 0;
        if (Boolean.TRUE.equals(req.moveOpenTasks())) {
            for (UUID gone : removed) {
                moved += jdbc.update("update tasks set assignee_id = ?, updated_at = now() where matter_id = ? and assignee_id = ?"
                        + " and status in ('OPEN','IN_PROGRESS')", req.leadUserId(), matterId, gone);
            }
        }
        audit.record("MATTER_LAWYERS_CHANGED", "MATTER", matterId.toString(),
                Map.of("lead", req.leadUserId().toString(), "supportingCount", supporting.size(), "tasksMoved", moved));
        tell(matterId, after, before, removed, req.leadUserId(), moved);
    }

    /** Everyone added is told they have a new matter; anyone removed is told they no longer do. */
    private void tell(UUID matterId, Set<UUID> after, Set<UUID> before, Set<UUID> removed, UUID lead, int moved) {
        String ref = jdbc.query("select reference from matters where id = ?", rs -> rs.next() ? rs.getString(1) : "", matterId);
        String link = "/matters/" + matterId;
        for (UUID u : after) {
            if (before.contains(u)) continue;
            notifications.notifyUser(u, "MATTER_ASSIGNED", "You were assigned to matter " + ref, link);
        }
        for (UUID u : removed) notifications.notifyUser(u, "MATTER_UNASSIGNED", "You were removed from matter " + ref, "/matters");
        if (moved > 0) notifications.notifyUser(lead, "TASK_ASSIGNED", moved + " open task(s) on matter " + ref + " were moved to you", "/tasks");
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
