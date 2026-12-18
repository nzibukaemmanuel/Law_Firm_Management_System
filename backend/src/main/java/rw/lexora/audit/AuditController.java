package rw.lexora.audit;

import java.time.LocalDate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import rw.lexora.audit.AuditQueryService.*;
import rw.lexora.common.api.ApiResponse;

/** Read-only: the audit trail can be viewed and filtered, never changed. */
@RestController
@RequestMapping("/api/v1/audit")
public class AuditController {
    private final AuditQueryService service;

    public AuditController(AuditQueryService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('AUDIT_READ')")
    public ApiResponse<Page> list(@RequestParam(required = false) String actor,
                                  @RequestParam(required = false) String action,
                                  @RequestParam(required = false) String entityType,
                                  @RequestParam(required = false) String entityId,
                                  @RequestParam(required = false) String outcome,
                                  @RequestParam(required = false) LocalDate from,
                                  @RequestParam(required = false) LocalDate to,
                                  @RequestParam(required = false) String q,
                                  @RequestParam(defaultValue = "0") int page,
                                  @RequestParam(defaultValue = "25") int size) {
        return ApiResponse.ok(service.search(new Filter(actor, action, entityType, entityId, outcome, from, to, q), page, size));
    }

    @GetMapping("/facets")
    @PreAuthorize("hasAuthority('AUDIT_READ')")
    public ApiResponse<Facets> facets() { return ApiResponse.ok(service.facets()); }
}
