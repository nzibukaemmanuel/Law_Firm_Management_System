package rw.lexora.approvals;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import rw.lexora.approvals.ApprovalService.Request;
import rw.lexora.common.api.ApiResponse;

@RestController
@RequestMapping("/api/v1/approvals")
public class ApprovalController {
    public record Decision(@Size(max = 500) String note) {}

    private final ApprovalService service;

    public ApprovalController(ApprovalService service) {
        this.service = service;
    }

    /** Approvers see every request; anyone else sees only their own. */
    @GetMapping
    @PreAuthorize("hasAnyAuthority('APPROVAL_DECIDE','BILLING_WRITE','PAYMENT_RECORD')")
    public ApiResponse<List<Request>> list(@RequestParam(required = false) String status) {
        return ApiResponse.ok(service.list(status));
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize("hasAuthority('APPROVAL_DECIDE')")
    public ApiResponse<Request> approve(@PathVariable UUID id, @Valid @RequestBody(required = false) Decision d) {
        return ApiResponse.ok(service.decide(id, true, d == null ? null : d.note()));
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("hasAuthority('APPROVAL_DECIDE')")
    public ApiResponse<Request> reject(@PathVariable UUID id, @Valid @RequestBody(required = false) Decision d) {
        return ApiResponse.ok(service.decide(id, false, d == null ? null : d.note()));
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAnyAuthority('BILLING_WRITE','PAYMENT_RECORD')")
    public ApiResponse<Request> cancel(@PathVariable UUID id) {
        return ApiResponse.ok(service.cancel(id));
    }
}
