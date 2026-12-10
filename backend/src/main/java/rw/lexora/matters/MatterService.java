package rw.lexora.matters;

import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.audit.AuditService;
import rw.lexora.clients.Client;
import rw.lexora.clients.ClientRepository;
import rw.lexora.clients.ClientStatus;
import rw.lexora.common.api.ApiException;
import rw.lexora.common.persistence.ReferenceGenerator;
import rw.lexora.identity.security.CurrentUser;
import rw.lexora.matters.MatterDtos.*;
import rw.lexora.matters.MatterRepositories.*;

@Service
@Transactional
public class MatterService {
    /** Allowed status transitions; anything else is rejected. */
    private static final Map<MatterStatus, Set<MatterStatus>> TRANSITIONS = Map.of(
            MatterStatus.NEW, EnumSet.of(MatterStatus.UNDER_REVIEW, MatterStatus.ACTIVE, MatterStatus.CLOSED),
            MatterStatus.UNDER_REVIEW, EnumSet.of(MatterStatus.ACTIVE, MatterStatus.ON_HOLD, MatterStatus.CLOSED),
            MatterStatus.ACTIVE, EnumSet.of(MatterStatus.PENDING, MatterStatus.ON_HOLD, MatterStatus.CLOSED),
            MatterStatus.PENDING, EnumSet.of(MatterStatus.ACTIVE, MatterStatus.ON_HOLD, MatterStatus.CLOSED),
            MatterStatus.ON_HOLD, EnumSet.of(MatterStatus.ACTIVE, MatterStatus.PENDING, MatterStatus.CLOSED),
            MatterStatus.CLOSED, EnumSet.of(MatterStatus.ACTIVE, MatterStatus.ARCHIVED),
            MatterStatus.ARCHIVED, EnumSet.noneOf(MatterStatus.class));

    private final MatterRepository matters;
    private final MatterAssignmentRepository assignments;
    private final MatterPartyRepository parties;
    private final MatterStatusHistoryRepository history;
    private final MatterEventRepository events;
    private final MatterCategoryRepository categories;
    private final DepartmentRepository departments;
    private final ClientRepository clients;
    private final MatterAccessService access;
    private final ReferenceGenerator references;
    private final AuditService audit;
    private final JdbcTemplate jdbc;

    public MatterService(MatterRepository matters, MatterAssignmentRepository assignments, MatterPartyRepository parties,
                         MatterStatusHistoryRepository history, MatterEventRepository events,
                         MatterCategoryRepository categories, DepartmentRepository departments,
                         ClientRepository clients, MatterAccessService access, ReferenceGenerator references,
                         AuditService audit, JdbcTemplate jdbc) {
        this.matters = matters;
        this.assignments = assignments;
        this.parties = parties;
        this.history = history;
        this.events = events;
        this.categories = categories;
        this.departments = departments;
        this.clients = clients;
        this.access = access;
        this.references = references;
        this.audit = audit;
        this.jdbc = jdbc;
    }

    // ---- queries -------------------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public Page<MatterSummary> search(String q, String status, String category, String priority, String client,
                                      String lead, int page, int size) {
        String pattern = "%" + (q == null ? "" : q.trim().toLowerCase().replace("%", "").replace("_", "")) + "%";
        String s = norm(status).toUpperCase();
        String p = norm(priority).toUpperCase();
        try {
            if (!s.isEmpty()) MatterStatus.valueOf(s);
            if (!p.isEmpty()) MatterPriority.valueOf(p);
            if (!norm(category).isEmpty()) UUID.fromString(category.trim());
            if (!norm(client).isEmpty()) UUID.fromString(client.trim());
            if (!norm(lead).isEmpty()) UUID.fromString(lead.trim());
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("INVALID_FILTER", "Unknown filter value");
        }
        var pageable = PageRequest.of(Math.max(0, page), Math.min(100, Math.max(1, size)),
                Sort.by(Sort.Order.desc("updatedAt")));
        Page<Matter> result = matters.search(access.canReadAll(), CurrentUser.require().id(), pattern, s,
                norm(category).toLowerCase(), p, norm(client).toLowerCase(), norm(lead).toLowerCase(), pageable);
        return result.map(this::summary);
    }

    @Transactional(readOnly = true)
    public MatterDetail get(UUID id) {
        return detail(access.requireReadable(id));
    }

    @Transactional(readOnly = true)
    public List<LawyerOption> assignableLawyers() {
        return jdbc.query("""
                select u.id, u.full_name, u.email,
                       bool_or(p.code = 'MATTER_WRITE') as can_lead
                from users u
                join user_roles ur on ur.user_id = u.id
                join role_permissions rp on rp.role_id = ur.role_id
                join permissions p on p.id = rp.permission_id
                where u.status = 'ACTIVE' and p.code in ('MATTER_WRITE', 'MATTER_READ')
                group by u.id, u.full_name, u.email
                order by u.full_name
                """, (rs, i) -> new LawyerOption(rs.getObject("id", UUID.class), rs.getString("full_name"),
                rs.getString("email"), rs.getBoolean("can_lead")));
    }

    @Transactional(readOnly = true)
    public List<TimelineEntry> timeline(UUID id) {
        access.requireReadable(id);
        boolean privilegedOk = CurrentUser.has("LEGAL_NOTES_READ");
        Map<UUID, String> names = userNames();
        List<TimelineEntry> out = new ArrayList<>();
        for (MatterStatusHistory h : history.findByMatterIdOrderByChangedAtDesc(id)) {
            String title = h.getFromStatus() == null ? "Matter opened as " + h.getToStatus()
                    : "Status changed from " + h.getFromStatus() + " to " + h.getToStatus();
            out.add(new TimelineEntry("STATUS", h.getId(), h.getChangedAt(), null, "STATUS_CHANGE", title,
                    h.getReason(), false, names.get(h.getChangedBy())));
        }
        for (MatterEvent e : events.findByMatterIdOrderByEventDateDescCreatedAtDesc(id)) {
            if (e.isPrivileged() && !privilegedOk) continue;
            out.add(eventEntry(e, names));
        }
        out.sort(Comparator.comparing(TimelineEntry::at).reversed());
        return out;
    }

    @Transactional(readOnly = true)
    public List<ActivityEntry> activity(UUID id) {
        access.requireReadable(id);
        return jdbc.query("""
                select action, actor_email, occurred_at from audit_log
                where entity_type = 'MATTER' and entity_id = ? order by occurred_at desc limit 100
                """, (rs, i) -> new ActivityEntry(rs.getString("action"), rs.getString("actor_email"),
                rs.getTimestamp("occurred_at").toInstant(), null), id.toString());
    }

    // ---- commands ------------------------------------------------------------------------------------------

    public MatterDetail create(MatterRequest req) {
        Client client = clients.findById(req.clientId())
                .orElseThrow(() -> ApiException.badRequest("CLIENT_NOT_FOUND", "Client not found"));
        if (client.getStatus() == ClientStatus.ARCHIVED) {
            throw ApiException.badRequest("CLIENT_ARCHIVED", "Cannot open a matter for an archived client");
        }
        requireCategory(req.categoryId());
        if (req.departmentId() != null) requireDepartment(req.departmentId());
        if (req.conflictCheckId() != null) requireClearedConflictCheck(req.conflictCheckId());

        UUID me = CurrentUser.require().id();
        UUID lead = req.leadUserId() == null ? me : req.leadUserId();
        List<UUID> supporting = distinctSupporting(req.supportingUserIds(), lead);
        if ((!lead.equals(me) || !supporting.isEmpty()) && !CurrentUser.has("MATTER_ASSIGN")) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN",
                    "You may only assign other lawyers if you hold the matter-assign permission");
        }
        requireEligible(lead, "MATTER_WRITE", "lead lawyer");
        supporting.forEach(u -> requireEligible(u, "MATTER_READ", "supporting lawyer"));

        Matter m = new Matter();
        m.setReference(references.matter());
        m.setTitle(req.title().trim());
        m.setDescription(blankToNull(req.description()));
        m.setCategoryId(req.categoryId());
        m.setClientId(req.clientId());
        m.setPriority(req.priority() == null ? MatterPriority.MEDIUM : req.priority());
        m.setDepartmentId(req.departmentId());
        m.setCourt(blankToNull(req.court()));
        m.setJurisdiction(blankToNull(req.jurisdiction()));
        m.setCaseNumber(blankToNull(req.caseNumber()));
        m.setConflictCheckId(req.conflictCheckId());
        m.setCreatedBy(me);
        final Matter saved = matters.save(m);

        assign(saved.getId(), lead, AssignmentRole.LEAD, me);
        supporting.forEach(u -> assign(saved.getId(), u, AssignmentRole.SUPPORTING, me));
        recordStatus(saved.getId(), null, MatterStatus.NEW, null);
        audit.record("MATTER_CREATED", "MATTER", saved.getId().toString(),
                Map.of("reference", saved.getReference(), "clientId", saved.getClientId().toString()));
        return detail(saved);
    }

    public MatterDetail update(UUID id, UpdateMatterRequest req) {
        Matter m = access.requireWritable(id);
        if (m.getStatus() == MatterStatus.ARCHIVED) {
            throw ApiException.conflict("Archived matters cannot be edited");
        }
        requireCategory(req.categoryId());
        if (req.departmentId() != null) requireDepartment(req.departmentId());
        m.setTitle(req.title().trim());
        m.setDescription(blankToNull(req.description()));
        m.setCategoryId(req.categoryId());
        m.setPriority(req.priority());
        m.setDepartmentId(req.departmentId());
        m.setCourt(blankToNull(req.court()));
        m.setJurisdiction(blankToNull(req.jurisdiction()));
        m.setCaseNumber(blankToNull(req.caseNumber()));
        matters.save(m);
        audit.record("MATTER_UPDATED", "MATTER", id.toString(), Map.of("reference", m.getReference()));
        return detail(m);
    }

    public MatterDetail changeStatus(UUID id, StatusChangeRequest req) {
        Matter m = access.requireWritable(id);
        MatterStatus from = m.getStatus();
        MatterStatus to = req.status();
        if (from == to || !TRANSITIONS.get(from).contains(to)) {
            throw ApiException.badRequest("INVALID_TRANSITION", "Cannot change status from " + from + " to " + to);
        }
        boolean reasonNeeded = to == MatterStatus.CLOSED || to == MatterStatus.ARCHIVED || from == MatterStatus.CLOSED;
        if (reasonNeeded && (req.reason() == null || req.reason().isBlank())) {
            throw ApiException.badRequest("REASON_REQUIRED", "A reason is required for this status change");
        }
        m.setStatus(to);
        if (to == MatterStatus.CLOSED) {
            m.setClosedOn(LocalDate.now());
            m.setClosureReason(req.reason().trim());
        } else if (from == MatterStatus.CLOSED && to == MatterStatus.ACTIVE) {
            m.setClosedOn(null);
            m.setClosureReason(null);
        }
        matters.save(m);
        recordStatus(id, from, to, blankToNull(req.reason()));
        audit.record("MATTER_STATUS_CHANGED", "MATTER", id.toString(),
                Map.of("from", from.name(), "to", to.name()));
        return detail(m);
    }

    public MatterDetail setLawyers(UUID id, LawyersRequest req) {
        Matter m = access.requireReadable(id);
        if (!access.canAssign(id)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "You may not change this matter's lawyers");
        }
        List<UUID> supporting = distinctSupporting(req.supportingUserIds(), req.leadUserId());
        requireEligible(req.leadUserId(), "MATTER_WRITE", "lead lawyer");
        supporting.forEach(u -> requireEligible(u, "MATTER_READ", "supporting lawyer"));
        UUID me = CurrentUser.require().id();
        assignments.deleteByMatterId(id);
        assignments.flush();
        assign(id, req.leadUserId(), AssignmentRole.LEAD, me);
        supporting.forEach(u -> assign(id, u, AssignmentRole.SUPPORTING, me));
        audit.record("MATTER_LAWYERS_CHANGED", "MATTER", id.toString(),
                Map.of("lead", req.leadUserId().toString(), "supportingCount", supporting.size()));
        return detail(m);
    }

    public PartyDto addParty(UUID matterId, PartyRequest req) {
        access.requireWritable(matterId);
        MatterParty p = new MatterParty();
        p.setMatterId(matterId);
        fill(p, req);
        p = parties.save(p);
        audit.record("MATTER_PARTY_ADDED", "MATTER", matterId.toString(), Map.of("type", req.type().name()));
        return PartyDto.from(p);
    }

    public PartyDto updateParty(UUID matterId, UUID partyId, PartyRequest req) {
        access.requireWritable(matterId);
        MatterParty p = party(matterId, partyId);
        fill(p, req);
        return PartyDto.from(parties.save(p));
    }

    public void removeParty(UUID matterId, UUID partyId) {
        access.requireWritable(matterId);
        parties.delete(party(matterId, partyId));
        audit.record("MATTER_PARTY_REMOVED", "MATTER", matterId.toString(), Map.of("partyId", partyId.toString()));
    }

    public TimelineEntry addEvent(UUID matterId, EventRequest req) {
        access.requireWritable(matterId);
        boolean privileged = req.privileged() == null || req.privileged();
        if (privileged && !CurrentUser.has("LEGAL_NOTES_WRITE")) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN",
                    "Only lawyers may record privileged notes; mark the entry as non-privileged instead");
        }
        MatterEvent e = new MatterEvent();
        e.setMatterId(matterId);
        e.setType(req.type());
        e.setTitle(req.title().trim());
        e.setBody(blankToNull(req.body()));
        e.setEventDate(req.eventDate() == null ? LocalDate.now() : req.eventDate());
        e.setPrivileged(privileged);
        e.setCreatedBy(CurrentUser.require().id());
        e = events.save(e);
        // Never put the note's content into the audit trail.
        audit.record("MATTER_EVENT_ADDED", "MATTER", matterId.toString(),
                Map.of("type", req.type().name(), "privileged", privileged));
        return eventEntry(e, userNames());
    }

    // ---- reference data ------------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<CategoryDto> categories() {
        return categories.findByActiveTrueOrderBySortOrderAscNameAsc().stream()
                .map(c -> new CategoryDto(c.getId(), c.getCode(), c.getName())).toList();
    }

    public CategoryDto addCategory(NameRequest req) {
        if (categories.existsByCodeIgnoreCase(req.code())) throw ApiException.conflict("Category code already exists");
        MatterCategory c = new MatterCategory();
        c.setCode(req.code());
        c.setName(req.name().trim());
        c = categories.save(c);
        audit.record("MATTER_CATEGORY_CREATED", "MATTER_CATEGORY", c.getId().toString(), Map.of("code", c.getCode()));
        return new CategoryDto(c.getId(), c.getCode(), c.getName());
    }

    @Transactional(readOnly = true)
    public List<DepartmentDto> departments() {
        return departments.findByActiveTrueOrderByName().stream()
                .map(d -> new DepartmentDto(d.getId(), d.getCode(), d.getName())).toList();
    }

    public DepartmentDto addDepartment(NameRequest req) {
        if (departments.existsByCodeIgnoreCase(req.code())) throw ApiException.conflict("Department code already exists");
        Department d = new Department();
        d.setCode(req.code());
        d.setName(req.name().trim());
        d = departments.save(d);
        audit.record("DEPARTMENT_CREATED", "DEPARTMENT", d.getId().toString(), Map.of("code", d.getCode()));
        return new DepartmentDto(d.getId(), d.getCode(), d.getName());
    }

    // ---- helpers -------------------------------------------------------------------------------------------

    private MatterSummary summary(Matter m) {
        CategoryDto cat = category(m.getCategoryId());
        Client c = clients.findById(m.getClientId()).orElse(null);
        return new MatterSummary(m.getId(), m.getReference(), m.getTitle(), m.getStatus(), m.getPriority(), cat,
                m.getClientId(), c == null ? null : c.getDisplayName(), c == null ? null : c.getReference(),
                leadName(m.getId()), m.getCourt(), m.getOpenedOn(), m.getUpdatedAt());
    }

    private MatterDetail detail(Matter m) {
        Client c = clients.findById(m.getClientId()).orElse(null);
        Map<UUID, String> names = userNames();
        List<LawyerRef> lawyers = assignments.findByMatterId(m.getId()).stream()
                .sorted(Comparator.comparing(MatterAssignment::getRole))
                .map(a -> new LawyerRef(a.getUserId(), names.getOrDefault(a.getUserId(), "Unknown"), a.getRole()))
                .toList();
        DepartmentDto dept = m.getDepartmentId() == null ? null : departments.findById(m.getDepartmentId())
                .map(d -> new DepartmentDto(d.getId(), d.getCode(), d.getName())).orElse(null);
        ConflictRef conflict = m.getConflictCheckId() == null ? null : jdbc.query(
                "select reference, decision from conflict_checks where id = ?",
                rs -> rs.next() ? new ConflictRef(m.getConflictCheckId(), rs.getString(1), rs.getString(2)) : null,
                m.getConflictCheckId());
        boolean write = access.canWrite(m.getId());
        AccessFlags flags = new AccessFlags(write, access.canAssign(m.getId()), CurrentUser.has("LEGAL_NOTES_READ"));
        return new MatterDetail(m.getId(), m.getReference(), m.getTitle(), m.getDescription(), m.getStatus(),
                m.getPriority(), category(m.getCategoryId()), m.getClientId(), c == null ? null : c.getDisplayName(),
                c == null ? null : c.getReference(), dept, m.getCourt(), m.getJurisdiction(), m.getCaseNumber(),
                m.getOpenedOn(), m.getClosedOn(), m.getClosureReason(),
                parties.findByMatterIdOrderByCreatedAt(m.getId()).stream().map(PartyDto::from).toList(), lawyers,
                conflict, flags, m.getCreatedAt(), m.getUpdatedAt());
    }

    private CategoryDto category(UUID id) {
        return categories.findById(id).map(c -> new CategoryDto(c.getId(), c.getCode(), c.getName())).orElse(null);
    }

    private String leadName(UUID matterId) {
        return jdbc.query("""
                select u.full_name from matter_assignments a join users u on u.id = a.user_id
                where a.matter_id = ? and a.role = 'LEAD'
                """, rs -> rs.next() ? rs.getString(1) : null, matterId);
    }

    private Map<UUID, String> userNames() {
        return jdbc.query("select id, full_name from users", rs -> {
            Map<UUID, String> map = new HashMap<>();
            while (rs.next()) map.put(rs.getObject(1, UUID.class), rs.getString(2));
            return map;
        });
    }

    private TimelineEntry eventEntry(MatterEvent e, Map<UUID, String> names) {
        return new TimelineEntry("EVENT", e.getId(), e.getCreatedAt(), e.getEventDate(), e.getType().name(),
                e.getTitle(), e.getBody(), e.isPrivileged(), names.get(e.getCreatedBy()));
    }

    private void assign(UUID matterId, UUID userId, AssignmentRole role, UUID by) {
        MatterAssignment a = new MatterAssignment();
        a.setMatterId(matterId);
        a.setUserId(userId);
        a.setRole(role);
        a.setAssignedBy(by);
        assignments.save(a);
    }

    private void recordStatus(UUID matterId, MatterStatus from, MatterStatus to, String reason) {
        MatterStatusHistory h = new MatterStatusHistory();
        h.setMatterId(matterId);
        h.setFromStatus(from);
        h.setToStatus(to);
        h.setReason(reason);
        h.setChangedBy(CurrentUser.require().id());
        history.save(h);
    }

    /** The user must be active and hold the permission the role on the matter implies. */
    private void requireEligible(UUID userId, String permission, String label) {
        Boolean ok = jdbc.queryForObject("""
                select exists (
                  select 1 from users u
                  join user_roles ur on ur.user_id = u.id
                  join role_permissions rp on rp.role_id = ur.role_id
                  join permissions p on p.id = rp.permission_id
                  where u.id = ? and u.status = 'ACTIVE' and p.code = ?)
                """, Boolean.class, userId, permission);
        if (!Boolean.TRUE.equals(ok)) {
            throw ApiException.badRequest("INVALID_ASSIGNEE", "The selected " + label + " cannot be assigned");
        }
    }

    private List<UUID> distinctSupporting(List<UUID> ids, UUID lead) {
        if (ids == null) return List.of();
        return ids.stream().filter(Objects::nonNull).filter(u -> !u.equals(lead)).distinct()
                .collect(Collectors.toList());
    }

    /** A matter may only reference a conflict check that found nothing, or that a reviewer cleared. */
    private void requireClearedConflictCheck(UUID checkId) {
        Boolean cleared = jdbc.queryForObject("""
                select exists (select 1 from conflict_checks where id = ?
                  and (status = 'NO_MATCHES' or (status = 'REVIEWED' and decision = 'NO_CONFLICT')))
                """, Boolean.class, checkId);
        if (!Boolean.TRUE.equals(cleared)) {
            throw new ApiException(HttpStatus.CONFLICT, "CONFLICT_NOT_CLEARED",
                    "The conflict check has not been cleared. A reviewer must record 'no conflict' first.");
        }
    }

    private void requireCategory(UUID id) {
        if (!categories.existsById(id)) throw ApiException.badRequest("INVALID_CATEGORY", "Unknown matter category");
    }

    private void requireDepartment(UUID id) {
        if (!departments.existsById(id)) throw ApiException.badRequest("INVALID_DEPARTMENT", "Unknown department");
    }

    private MatterParty party(UUID matterId, UUID partyId) {
        return parties.findById(partyId).filter(p -> p.getMatterId().equals(matterId))
                .orElseThrow(() -> ApiException.notFound("Party"));
    }

    private void fill(MatterParty p, PartyRequest r) {
        p.setType(r.type());
        p.setName(r.name().trim());
        p.setDescription(blankToNull(r.description()));
        p.setEmail(blankToNull(r.email()));
        p.setPhone(blankToNull(r.phone()));
    }

    private static String norm(String s) { return s == null ? "" : s.trim(); }

    private static String blankToNull(String s) { return s == null || s.isBlank() ? null : s.trim(); }
}
