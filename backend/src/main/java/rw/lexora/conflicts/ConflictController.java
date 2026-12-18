package rw.lexora.conflicts;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import rw.lexora.common.api.ApiResponse;
import rw.lexora.conflicts.ConflictDtos.*;

@RestController
@RequestMapping("/api/v1/conflicts/checks")
public class ConflictController {
    private final ConflictService service;

    public ConflictController(ConflictService service) {
        this.service = service;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('CONFLICT_CHECK')")
    public ApiResponse<CheckDetail> run(@Valid @RequestBody CheckRequest req) {
        return ApiResponse.ok(service.run(req));
    }

    @GetMapping
    @PreAuthorize("hasAnyAuthority('CONFLICT_CHECK','CONFLICT_REVIEW')")
    public ApiResponse<List<CheckSummary>> list() {
        return ApiResponse.ok(service.list());
    }

    @GetMapping("/quick")
    @PreAuthorize("hasAnyAuthority('CONFLICT_CHECK','CONFLICT_REVIEW')")
    public ApiResponse<List<QuickMatch>> quick(@RequestParam String name) {
        return ApiResponse.ok(service.quick(name));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyAuthority('CONFLICT_CHECK','CONFLICT_REVIEW')")
    public ApiResponse<CheckDetail> get(@PathVariable UUID id) {
        return ApiResponse.ok(service.get(id));
    }

    @PostMapping("/{id}/review")
    @PreAuthorize("hasAuthority('CONFLICT_REVIEW')")
    public ApiResponse<CheckDetail> review(@PathVariable UUID id, @Valid @RequestBody ReviewRequest req) {
        return ApiResponse.ok(service.review(id, req));
    }
}
