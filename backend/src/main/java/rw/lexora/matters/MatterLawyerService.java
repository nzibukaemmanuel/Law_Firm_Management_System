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
import java.util.ArrayList;
import rw.lexora.matters.MatterDtos.BulkReassignItem;
import rw.lexora.matters.MatterDtos.BulkReassignRequest;
import rw.lexora.matters.MatterDtos.BulkReassignResult;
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

    public static final int BULK_LIMIT = 100;

    /** Hands matters to a new lead one by one; a matter that cannot be moved is reported and does not stop the rest. */
    public BulkReassignResult bulkReassign(BulkReassignRequest req) {
        if ((req.matterIds() == null || req.matterIds().isEmpty()) == (req.fromUserId() == null)) {
            throw ApiException.badRequest("INVALID_BULK", "Choose either the matters to hand over or the lawyer whose open matters to hand over");
        }
        List<UUID> ids = req.matterIds() != null && !req.matterIds().isEmpty()
                ? req.matterIds().stream().filter(Objects::nonNull).distinct().toList()
                : jdbc.queryForList("select a.matter_id from matter_assignments a join matters m on m.id = a.matter_id"
                        + " where a.user_id = ? and a.role = 'LEAD' and m.status not in ('CLOSED','ARCHIVED') order by m.reference", UUID.class, req.fromUserId());
        if (ids.size() > BULK_LIMIT) {
            throw ApiException.badRequest("TOO_MANY", "Hand over at most " + BULK_LIMIT + " matters at a time (you chose " + ids.size() + ")");
        }
        lookups.requireEligible(req.newLeadUserId(), "MATTER_WRITE", "lead lawyer");
        var items = new ArrayList<BulkReassignItem>();
        int done = 0;
        for (UUID id : ids) {
            String ref = jdbc.query("select reference from matters where id = ?", rs -> rs.next() ? rs.getString(1) : null, id);
            if (ref == null || !access.canRead(id)) { items.add(new BulkReassignItem(id, ref, false, "Matter not found")); continue; }
            try {
                var current = assignments.findByMatterId(id);
                UUID oldLead = current.stream().filter(a -> a.getRole() == AssignmentRole.LEAD).map(MatterAssignment::getUserId).findFirst().orElse(null);
                if (req.newLeadUserId().equals(oldLead)) { items.add(new BulkReassignItem(id, ref, false, "Already led by this lawyer")); continue; }
                var supporting = new ArrayList<UUID>(current.stream().filter(a -> a.getRole() == AssignmentRole.SUPPORTING).map(MatterAssignment::getUserId).toList());
                if (Boolean.TRUE.equals(req.keepPreviousLead()) && oldLead != null) supporting.add(oldLead);
                replace(id, new LawyersRequest(req.newLeadUserId(), supporting, req.moveOpenTasks()));
                items.add(new BulkReassignItem(id, ref, true, null));
                done++;
            } catch (ApiException e) {
                items.add(new BulkReassignItem(id, ref, false, e.getMessage()));
            }
        }
        audit.record("MATTERS_BULK_REASSIGNED", "MATTER", null,
                Map.of("newLead", req.newLeadUserId().toString(), "requested", ids.size(), "done", done));
        return new BulkReassignResult(ids.size(), done, ids.size() - done, items);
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
