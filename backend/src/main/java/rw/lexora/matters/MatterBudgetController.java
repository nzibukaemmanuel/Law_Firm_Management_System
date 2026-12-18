package rw.lexora.matters;

import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import rw.lexora.common.api.ApiResponse;

@RestController
@RequestMapping("/api/v1/matters/{id}/budget")
public class MatterBudgetController {
    public record BudgetRequest(Long amount) {}

    private final MatterBudgetService service;

    public MatterBudgetController(MatterBudgetService service) { this.service = service; }

    @GetMapping
    @PreAuthorize("hasAnyAuthority('MATTER_WRITE','BILLING_READ')")
    public ApiResponse<MatterBudgetService.Status> get(@PathVariable UUID id) { return ApiResponse.ok(service.status(id)); }

    @PutMapping
    @PreAuthorize("hasAuthority('MATTER_WRITE')")
    public ApiResponse<MatterBudgetService.Status> set(@PathVariable UUID id, @RequestBody BudgetRequest req) { return ApiResponse.ok(service.set(id, req.amount())); }
}
