package rw.lexora.identity.admin;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import rw.lexora.common.api.ApiResponse;
import rw.lexora.identity.admin.AdminDtos.*;

@RestController
@RequestMapping("/api/v1")
public class RoleAdminController {
    private final RoleAdminService service;

    public RoleAdminController(RoleAdminService service) {
        this.service = service;
    }

    @GetMapping("/roles")
    @PreAuthorize("hasAnyAuthority('USER_READ','ROLE_MANAGE')")
    public ApiResponse<List<RoleDto>> roles() {
        return ApiResponse.ok(service.listRoles());
    }

    @GetMapping("/permissions")
    @PreAuthorize("hasAnyAuthority('USER_READ','ROLE_MANAGE')")
    public ApiResponse<List<PermissionDto>> permissions() {
        return ApiResponse.ok(service.listPermissions());
    }

    @PostMapping("/roles")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('ROLE_MANAGE')")
    public ApiResponse<RoleDto> create(@Valid @RequestBody CreateRoleRequest req) {
        return ApiResponse.ok(service.create(req));
    }

    @PutMapping("/roles/{id}/permissions")
    @PreAuthorize("hasAuthority('ROLE_MANAGE')")
    public ApiResponse<RoleDto> setPermissions(@PathVariable UUID id, @Valid @RequestBody PermissionsRequest req) {
        return ApiResponse.ok(service.setPermissions(id, req.permissionCodes()));
    }
}