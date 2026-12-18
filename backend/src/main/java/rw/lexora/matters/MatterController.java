package rw.lexora.matters;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import rw.lexora.common.api.ApiResponse;
import rw.lexora.common.api.PageResponse;
import rw.lexora.matters.MatterDtos.*;

/**
 * Method-level checks verify the PERMISSION; {@link MatterAccessService} then verifies the RECORD
 * (assignment) inside the service layer.
 */
@RestController
@RequestMapping("/api/v1")
public class MatterController {
    private static final String READ = "hasAnyAuthority('MATTER_READ','MATTER_READ_ALL')";
    private final MatterService service;
    private final MatterTimelineService timelineService;
    private final MatterPartyService partyService;
    private final MatterReferenceService referenceService;

    public MatterController(MatterService service, MatterTimelineService timelineService,
                            MatterReferenceService referenceService, MatterPartyService partyService) {
        this.partyService = partyService;
        this.timelineService = timelineService;
        this.referenceService = referenceService;
        this.service = service;
    }

    @GetMapping("/matters")
    @PreAuthorize(READ)
    public ApiResponse<PageResponse<MatterSummary>> search(@RequestParam(required = false) String q,
                                                           @RequestParam(required = false) String status,
                                                           @RequestParam(required = false) String category,
                                                           @RequestParam(required = false) String priority,
                                                           @RequestParam(required = false) String client,
                                                           @RequestParam(required = false) String lead,
                                                           @RequestParam(defaultValue = "0") int page,
                                                           @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(PageResponse.of(service.search(new MatterSearchCriteria(q, status, category, priority, client, lead), page, size)));
    }

    @GetMapping("/matters/assignable-lawyers")
    @PreAuthorize("hasAnyAuthority('MATTER_WRITE','MATTER_ASSIGN')")
    public ApiResponse<List<LawyerOption>> assignable() {
        return ApiResponse.ok(service.assignableLawyers());
    }

    @GetMapping("/matters/{id}")
    @PreAuthorize(READ)
    public ApiResponse<MatterDetail> get(@PathVariable UUID id) {
        return ApiResponse.ok(service.get(id));
    }

    @PostMapping("/matters")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('MATTER_WRITE')")
    public ApiResponse<MatterDetail> create(@Valid @RequestBody MatterRequest req) {
        return ApiResponse.ok(service.create(req));
    }

    @PutMapping("/matters/{id}")
    @PreAuthorize("hasAuthority('MATTER_WRITE')")
    public ApiResponse<MatterDetail> update(@PathVariable UUID id, @Valid @RequestBody UpdateMatterRequest req) {
        return ApiResponse.ok(service.update(id, req));
    }

    @GetMapping("/matters/{id}/closing-check")
    @PreAuthorize(READ)
    public ApiResponse<MatterClosingService.ClosingCheck> closingCheck(@PathVariable UUID id) {
        return ApiResponse.ok(service.closingCheck(id));
    }

    @PostMapping("/matters/{id}/status")
    @PreAuthorize("hasAuthority('MATTER_WRITE')")
    public ApiResponse<MatterDetail> status(@PathVariable UUID id, @Valid @RequestBody StatusChangeRequest req) {
        return ApiResponse.ok(service.changeStatus(id, req));
    }

    @PutMapping("/matters/{id}/lawyers")
    @PreAuthorize(READ)
    public ApiResponse<MatterDetail> lawyers(@PathVariable UUID id, @Valid @RequestBody LawyersRequest req) {
        return ApiResponse.ok(service.setLawyers(id, req));
    }

    @PostMapping("/matters/bulk-reassign")
    @PreAuthorize("hasAnyAuthority('MATTER_ASSIGN','MATTER_WRITE')")
    public ApiResponse<BulkReassignResult> bulkReassign(@Valid @RequestBody BulkReassignRequest req) {
        return ApiResponse.ok(service.bulkReassign(req));
    }

    @PostMapping("/matters/{id}/parties")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('MATTER_WRITE')")
    public ApiResponse<PartyDto> addParty(@PathVariable UUID id, @Valid @RequestBody PartyRequest req) {
        return ApiResponse.ok(partyService.add(id, req));
    }

    @PutMapping("/matters/{id}/parties/{partyId}")
    @PreAuthorize("hasAuthority('MATTER_WRITE')")
    public ApiResponse<PartyDto> updateParty(@PathVariable UUID id, @PathVariable UUID partyId,
                                             @Valid @RequestBody PartyRequest req) {
        return ApiResponse.ok(partyService.update(id, partyId, req));
    }

    @DeleteMapping("/matters/{id}/parties/{partyId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('MATTER_WRITE')")
    public void removeParty(@PathVariable UUID id, @PathVariable UUID partyId) {
        partyService.remove(id, partyId);
    }

    @GetMapping("/matters/{id}/timeline")
    @PreAuthorize(READ)
    public ApiResponse<List<TimelineEntry>> timeline(@PathVariable UUID id) {
        return ApiResponse.ok(timelineService.timeline(id));
    }

    @PostMapping("/matters/{id}/events")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('MATTER_WRITE')")
    public ApiResponse<TimelineEntry> addEvent(@PathVariable UUID id, @Valid @RequestBody EventRequest req) {
        return ApiResponse.ok(timelineService.addEvent(id, req));
    }

    @GetMapping("/matters/{id}/activity")
    @PreAuthorize(READ)
    public ApiResponse<List<ActivityEntry>> activity(@PathVariable UUID id) {
        return ApiResponse.ok(timelineService.activity(id));
    }

    @GetMapping("/matter-categories")
    @PreAuthorize("hasAnyAuthority('MATTER_READ','MATTER_READ_ALL','MATTER_WRITE','SETTINGS_MANAGE')")
    public ApiResponse<List<CategoryDto>> categories() {
        return ApiResponse.ok(referenceService.categories());
    }

    @PostMapping("/matter-categories")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('SETTINGS_MANAGE')")
    public ApiResponse<CategoryDto> addCategory(@Valid @RequestBody NameRequest req) {
        return ApiResponse.ok(referenceService.addCategory(req));
    }

    @GetMapping("/departments")
    @PreAuthorize("hasAnyAuthority('STAFF_READ','MATTER_WRITE','STAFF_WRITE')")
    public ApiResponse<List<DepartmentDto>> departments() {
        return ApiResponse.ok(referenceService.departments());
    }

    @PostMapping("/departments")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('STAFF_WRITE')")
    public ApiResponse<DepartmentDto> addDepartment(@Valid @RequestBody NameRequest req) {
        return ApiResponse.ok(referenceService.addDepartment(req));
    }
}
