package rw.lexora.retention;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import rw.lexora.common.api.ApiResponse;
import rw.lexora.retention.RetentionService.*;

@RestController
@RequestMapping("/api/v1/retention")
@PreAuthorize("hasAuthority('RETENTION_MANAGE')")
public class RetentionController {
    private final RetentionService service;

    public RetentionController(RetentionService service) {
        this.service = service;
    }

    @GetMapping("/summary")
    public ApiResponse<Summary> summary() { return ApiResponse.ok(service.summary()); }

    /** scope: due (past retention, the default), soon (next 90 days) or hold (legal hold). */
    @GetMapping("/documents")
    public ApiResponse<List<Item>> items(@RequestParam(required = false) String scope) { return ApiResponse.ok(service.items(scope)); }

    @PostMapping("/documents/{id}/extend")
    public ApiResponse<Item> extend(@PathVariable UUID id, @Valid @RequestBody ExtendRequest req) { return ApiResponse.ok(service.extend(id, req)); }

    @PostMapping("/documents/{id}/hold")
    public ApiResponse<Item> hold(@PathVariable UUID id, @Valid @RequestBody ReasonRequest req) { return ApiResponse.ok(service.placeHold(id, req)); }

    @PostMapping("/documents/{id}/release-hold")
    public ApiResponse<Item> release(@PathVariable UUID id, @Valid @RequestBody ReasonRequest req) { return ApiResponse.ok(service.releaseHold(id, req)); }

    /** 202 when the disposal now waits for a second person to approve it; 200 when approvals are switched off and it ran. */
    @PostMapping("/documents/{id}/dispose")
    public ResponseEntity<ApiResponse<Result>> dispose(@PathVariable UUID id, @Valid @RequestBody ReasonRequest req) {
        Result r = service.requestDisposal(id, req);
        return ResponseEntity.status(r.approval() == null ? HttpStatus.OK : HttpStatus.ACCEPTED).body(ApiResponse.ok(r));
    }

    @GetMapping("/disposals")
    public ApiResponse<List<Disposal>> disposals() { return ApiResponse.ok(service.disposals()); }
}
