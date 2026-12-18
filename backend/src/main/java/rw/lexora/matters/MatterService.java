package rw.lexora.matters;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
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
import rw.lexora.matters.MatterRepositories.MatterRepository;

/** Core matter lifecycle: search, create, update and status changes. Parties, lawyers and timeline have own services. */
@Service
@Transactional
public class MatterService {
    /** The firm operates in Rwanda; business dates use this zone rather than the server default. */
    public static final ZoneId FIRM_ZONE = ZoneId.of("Africa/Kigali");
    private static final String ENTITY = "MATTER";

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
    private final ClientRepository clients;
    private final MatterAccessService access;
    private final MatterReferenceService reference;
    private final MatterTimelineService timeline;
    private final MatterPartyService partyService;
    private final MatterLawyerService lawyerService;
    private final MatterLookups lookups;
    private final ReferenceGenerator references;
    private final AuditService audit;
    private final JdbcTemplate jdbc;
    private final MatterClosingService closing;

    public MatterService(MatterRepository matters, ClientRepository clients, MatterAccessService access,
                         MatterReferenceService reference, MatterTimelineService timeline,
                         MatterPartyService partyService, MatterLawyerService lawyerService, MatterLookups lookups,
                         ReferenceGenerator references, AuditService audit, JdbcTemplate jdbc) {
        this.matters = matters;
        this.clients = clients;
        this.access = access;
        this.reference = reference;
        this.timeline = timeline;
        this.partyService = partyService;
        this.lawyerService = lawyerService;
        this.lookups = lookups;
        this.references = references;
        this.audit = audit;
        this.jdbc = jdbc;
        this.closing = new MatterClosingService(jdbc);
    }

    // ---- queries -------------------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public Page<MatterSummary> search(MatterSearchCriteria c, int page, int size) {
        String pattern = "%" + (c.q() == null ? "" : c.q().trim().toLowerCase().replace("%", "").replace("_", "")) + "%";
        String s = norm(c.status()).toUpperCase();
        String p = norm(c.priority()).toUpperCase();
        try {
            if (!s.isEmpty()) MatterStatus.valueOf(s);
            if (!p.isEmpty()) MatterPriority.valueOf(p);
            for (String id : new String[]{c.category(), c.client(), c.lead()}) {
                if (!norm(id).isEmpty()) UUID.fromString(id.trim());
            }
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("INVALID_FILTER", "Unknown filter value");
        }
        var pageable = PageRequest.of(Math.max(0, page), Math.clamp(size, 1, 100),
                Sort.by(Sort.Order.desc("updatedAt")));
        Page<Matter> result = matters.search(access.canReadAll(), CurrentUser.require().id(), pattern, s,
                norm(c.category()).toLowerCase(), p, norm(c.client()).toLowerCase(), norm(c.lead()).toLowerCase(),
                pageable);
        return result.map(this::summary);
    }

    @Transactional(readOnly = true)
    public MatterDetail get(UUID id) {
        return detail(access.requireReadable(id));
    }

    @Transactional(readOnly = true)
    public List<LawyerOption> assignableLawyers() {
        return lookups.assignableLawyers();
    }

    // ---- commands ------------------------------------------------------------------------------------------

    public MatterDetail create(MatterRequest req) {
        Client client = clients.findById(req.clientId())
                .orElseThrow(() -> ApiException.badRequest("CLIENT_NOT_FOUND", "Client not found"));
        if (client.getStatus() == ClientStatus.ARCHIVED) {
            throw ApiException.badRequest("CLIENT_ARCHIVED", "Cannot open a matter for an archived client");
        }
        reference.requireCategory(req.categoryId());
        if (req.departmentId() != null) reference.requireDepartment(req.departmentId());
        boolean override = false;
        if (req.conflictCheckId() != null) {
            lookups.requireClearedConflictCheck(req.conflictCheckId(), req.clientId());
        } else {
            if (req.conflictOverrideReason() == null || req.conflictOverrideReason().isBlank()) {
                throw ApiException.badRequest("CONFLICT_CHECK_REQUIRED",
                        "Run a conflict check before opening a matter. A partner may open one without a check by giving a reason.");
            }
            if (!CurrentUser.has("CONFLICT_REVIEW")) {
                throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN",
                        "Only a partner who can review conflict checks may open a matter without one");
            }
            override = true;
        }

        UUID me = CurrentUser.require().id();
        UUID lead = req.leadUserId() == null ? me : req.leadUserId();
        List<UUID> supporting = lawyerService.distinctSupporting(req.supportingUserIds(), lead);
        if ((!lead.equals(me) || !supporting.isEmpty()) && !CurrentUser.has("MATTER_ASSIGN")) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN",
                    "You may only assign other lawyers if you hold the matter-assign permission");
        }
        lawyerService.validate(lead, supporting);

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
        if (override) {
            m.setConflictOverrideReason(req.conflictOverrideReason().trim());
            m.setConflictOverrideBy(me);
        }
        m.setOpenedOn(LocalDate.now(FIRM_ZONE));
        m.setCreatedBy(me);
        final Matter saved = matters.save(m);

        lawyerService.assignInitial(saved.getId(), lead, supporting, me);
        timeline.recordStatus(saved.getId(), null, MatterStatus.NEW, null);
        audit.record("MATTER_CREATED", ENTITY, saved.getId().toString(),
                Map.of("reference", saved.getReference(), "clientId", saved.getClientId().toString()));
        if (override) {
            audit.record("MATTER_CONFLICT_OVERRIDDEN", ENTITY, saved.getId().toString(),
                    Map.of("reference", saved.getReference()));
        }
        return detail(saved);
    }

    public MatterDetail update(UUID id, UpdateMatterRequest req) {
        Matter m = access.requireWritable(id);
        if (m.getStatus() == MatterStatus.ARCHIVED) {
            throw ApiException.conflict("Archived matters cannot be edited");
        }
        reference.requireCategory(req.categoryId());
        if (req.departmentId() != null) reference.requireDepartment(req.departmentId());
        m.setTitle(req.title().trim());
        m.setDescription(blankToNull(req.description()));
        m.setCategoryId(req.categoryId());
        m.setPriority(req.priority());
        m.setDepartmentId(req.departmentId());
        m.setCourt(blankToNull(req.court()));
        m.setJurisdiction(blankToNull(req.jurisdiction()));
        m.setCaseNumber(blankToNull(req.caseNumber()));
        matters.save(m);
        audit.record("MATTER_UPDATED", ENTITY, id.toString(), Map.of("reference", m.getReference()));
        return detail(m);
    }

    public MatterClosingService.ClosingCheck closingCheck(UUID id) {
        access.requireReadable(id);
        return closing.check(id);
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
        int openItems = 0;
        if (to == MatterStatus.CLOSED) {
            openItems = closing.check(id).items().size();
            if (openItems > 0 && !Boolean.TRUE.equals(req.acknowledgeOpenItems())) {
                throw new ApiException(HttpStatus.CONFLICT, "OPEN_ITEMS", "This matter still has " + openItems
                        + " open item(s). Review them and confirm to close anyway.");
            }
        }
        m.setStatus(to);
        if (to == MatterStatus.CLOSED) {
            m.setClosedOn(LocalDate.now(FIRM_ZONE));
            m.setClosureReason(req.reason().trim());
        } else if (from == MatterStatus.CLOSED && to == MatterStatus.ACTIVE) {
            m.setClosedOn(null);
            m.setClosureReason(null);
        }
        matters.save(m);
        timeline.recordStatus(id, from, to, blankToNull(req.reason()));
        audit.record("MATTER_STATUS_CHANGED", ENTITY, id.toString(), Map.of("from", from.name(), "to", to.name(), "openItems", openItems));
        return detail(m);
    }

    public BulkReassignResult bulkReassign(BulkReassignRequest req) {
        return lawyerService.bulkReassign(req);
    }

    public MatterDetail setLawyers(UUID id, LawyersRequest req) {
        Matter m = access.requireReadable(id);
        lawyerService.replace(id, req);
        return detail(m);
    }

    // ---- helpers -------------------------------------------------------------------------------------------

    private MatterSummary summary(Matter m) {
        Client c = clients.findById(m.getClientId()).orElse(null);
        String clientName = c == null ? null : c.getDisplayName();
        String clientRef = c == null ? null : c.getReference();
        return new MatterSummary(m.getId(), m.getReference(), m.getTitle(), m.getStatus(), m.getPriority(),
                reference.category(m.getCategoryId()), m.getClientId(), clientName, clientRef, leadName(m.getId()),
                m.getCourt(), m.getOpenedOn(), m.getUpdatedAt());
    }

    private MatterDetail detail(Matter m) {
        Client c = clients.findById(m.getClientId()).orElse(null);
        String clientName = c == null ? null : c.getDisplayName();
        String clientRef = c == null ? null : c.getReference();
        AccessFlags flags = new AccessFlags(access.canWrite(m.getId()), access.canAssign(m.getId()),
                CurrentUser.has("LEGAL_NOTES_READ"));
        return new MatterDetail(m.getId(), m.getReference(), m.getTitle(), m.getDescription(), m.getStatus(),
                m.getPriority(), reference.category(m.getCategoryId()), m.getClientId(), clientName, clientRef,
                reference.department(m.getDepartmentId()), m.getCourt(), m.getJurisdiction(), m.getCaseNumber(),
                m.getOpenedOn(), m.getClosedOn(), m.getClosureReason(), partyService.list(m.getId()),
                lawyerService.lawyersOf(m.getId()), lookups.conflictRef(m.getConflictCheckId()), flags,
                m.getCreatedAt(), m.getUpdatedAt());
    }

    private String leadName(UUID matterId) {
        return jdbc.query("""
                select u.full_name from matter_assignments a join users u on u.id = a.user_id
                where a.matter_id = ? and a.role = 'LEAD'
                """, rs -> rs.next() ? rs.getString(1) : null, matterId);
    }

    private static String norm(String s) { return s == null ? "" : s.trim(); }

    private static String blankToNull(String s) { return s == null || s.isBlank() ? null : s.trim(); }
}
