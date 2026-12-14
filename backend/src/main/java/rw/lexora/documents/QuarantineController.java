package rw.lexora.documents;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import rw.lexora.common.api.ApiResponse;

/** Administrator view of files that failed a virus scan. */
@RestController
@RequestMapping("/api/v1/document-quarantine")
@PreAuthorize("hasAuthority('SETTINGS_MANAGE')")
public class QuarantineController {
    public record ReleaseRequest(@NotBlank @Size(max = 500) String reason) {}

    private final DocumentRescanService service;

    public QuarantineController(DocumentRescanService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<List<DocumentRescanService.QuarantinedFile>> list() {
        return ApiResponse.ok(service.quarantined());
    }

    /** Scans the next batch now instead of waiting for the hourly run. */
    @PostMapping("/rescan")
    public ApiResponse<DocumentRescanService.Result> rescan() {
        return ApiResponse.ok(service.runOnce());
    }

    @PostMapping("/{versionId}/release")
    public ApiResponse<Void> release(@PathVariable UUID versionId, @Valid @RequestBody ReleaseRequest req) {
        service.release(versionId, req.reason().trim());
        return ApiResponse.ok(null);
    }
}
