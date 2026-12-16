package rw.lexora.system;

import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import rw.lexora.common.api.ApiResponse;

/** What the System status page shows. Administrators only. */
@RestController
@RequestMapping("/api/v1/admin/status")
@PreAuthorize("hasAuthority('SETTINGS_MANAGE')")
public class SystemStatusController {
    public record Status(SystemStatusService.State overall, List<SystemStatusService.Check> checks) {}

    private final SystemStatusService service;

    public SystemStatusController(SystemStatusService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<Status> status() {
        List<SystemStatusService.Check> checks = service.checks();
        return ApiResponse.ok(new Status(SystemStatusService.overall(checks), checks));
    }
}
