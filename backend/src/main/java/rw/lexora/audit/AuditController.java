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

    /** PDF of the filtered entries (newest 2000), for reading or printing. Exporting is itself recorded. */
    @GetMapping("/export.pdf")
    @PreAuthorize("hasAuthority('AUDIT_READ')")
    public ResponseEntity<byte[]> exportPdf(@RequestParam(required = false) String actor,
                                            @RequestParam(required = false) String action,
                                            @RequestParam(required = false) String entityType,
                                            @RequestParam(required = false) String entityId,
                                            @RequestParam(required = false) String outcome,
                                            @RequestParam(required = false) LocalDate from,
                                            @RequestParam(required = false) LocalDate to,
                                            @RequestParam(required = false) String q) throws java.io.IOException {
        var page = service.search(new Filter(actor, action, entityType, entityId, outcome, from, to, q), 0, 100);
        var items = new java.util.ArrayList<>(page.items());
        for (int pg = 1; items.size() < 2000 && (long) pg * 100 < page.total(); pg++) {
            items.addAll(service.search(new Filter(actor, action, entityType, entityId, outcome, from, to, q), pg, 100).items());
        }
        var rows = items.stream().limit(2000).map(e -> java.util.List.of(e.occurredAt(), e.actorEmail() == null ? "System" : e.actorEmail(), e.action(),
                e.entityType() == null ? "" : e.entityType(), e.entityId() == null ? "" : e.entityId(), e.outcome(), e.details() == null ? "" : e.details())).toList();
        audit.record("AUDIT_EXPORTED", "AUDIT", null, Map.of("rows", rows.size(), "matching", page.total(), "format", "pdf"));
        byte[] pdf = rw.lexora.common.api.TablePdf.build("Audit trail", page.total() > rows.size() ? "Showing the newest " + rows.size() + " of " + page.total() + " matching entries." : rows.size() + " entr(ies).",
                java.util.List.of("When (UTC)", "Done by", "Action", "Record type", "Record", "Result", "Details"), rows);
        return rw.lexora.common.api.TablePdf.download("audit-trail.pdf", pdf);
    }

    @GetMapping("/facets")
    @PreAuthorize("hasAuthority('AUDIT_READ')")
    public ApiResponse<Facets> facets() { return ApiResponse.ok(service.facets()); }
}
