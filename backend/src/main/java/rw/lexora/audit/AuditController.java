package rw.lexora.audit;

import java.time.LocalDate;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import rw.lexora.audit.AuditQueryService.*;
import rw.lexora.common.api.ApiResponse;

/** Read-only: the audit trail can be viewed and filtered, never changed. */
@RestController
@RequestMapping("/api/v1/audit")
public class AuditController {
    private final AuditQueryService service;
    private final AuditService audit;

    public AuditController(AuditQueryService service, AuditService audit) {
        this.service = service;
        this.audit = audit;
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

    /** CSV of the filtered entries (newest 5000). Exporting is itself recorded. */
    @GetMapping("/export.csv")
    @PreAuthorize("hasAuthority('AUDIT_READ')")
    public ResponseEntity<byte[]> export(@RequestParam(required = false) String actor,
                                         @RequestParam(required = false) String action,
                                         @RequestParam(required = false) String entityType,
                                         @RequestParam(required = false) String entityId,
                                         @RequestParam(required = false) String outcome,
                                         @RequestParam(required = false) LocalDate from,
                                         @RequestParam(required = false) LocalDate to,
                                         @RequestParam(required = false) String q) {
        var page = service.export(new Filter(actor, action, entityType, entityId, outcome, from, to, q));
        audit.record("AUDIT_EXPORTED", "AUDIT", null, Map.of("rows", page.items().size(), "matching", page.total()));
        byte[] body = AuditCsv.build(page.items()).getBytes(StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"audit-trail.csv\"")
                .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .body(body);
    }

    @GetMapping("/facets")
    @PreAuthorize("hasAuthority('AUDIT_READ')")
    public ApiResponse<Facets> facets() { return ApiResponse.ok(service.facets()); }
}
