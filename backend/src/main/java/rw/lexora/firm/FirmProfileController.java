package rw.lexora.firm;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import rw.lexora.common.api.ApiResponse;

@RestController
@RequestMapping("/api/v1/admin/firm-profile")
public class FirmProfileController {
    private final FirmProfileService service;

    public FirmProfileController(FirmProfileService service) { this.service = service; }

    @GetMapping
    @PreAuthorize("hasAuthority('SETTINGS_MANAGE')")
    public ApiResponse<FirmProfile> get() { return ApiResponse.ok(service.get()); }

    @PutMapping
    @PreAuthorize("hasAuthority('SETTINGS_MANAGE')")
    public ApiResponse<FirmProfile> save(@RequestBody FirmProfile p) { return ApiResponse.ok(service.save(p)); }
}
