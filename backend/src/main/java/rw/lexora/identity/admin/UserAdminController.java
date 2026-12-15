package rw.lexora.identity.admin;

import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import rw.lexora.common.api.ApiResponse;
import rw.lexora.common.api.PageResponse;
import rw.lexora.identity.admin.AdminDtos.*;

@RestController
@RequestMapping("/api/v1/users")
public class UserAdminController {
    private final UserAdminService service;

    public UserAdminController(UserAdminService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('USER_READ')")
    public ApiResponse<PageResponse<UserDto>> list(@RequestParam(required = false) String q,
                                                   @RequestParam(required = false) String status,
                                                   @RequestParam(defaultValue = "0") int page,
                                                   @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(PageResponse.of(service.list(q, status, page, size)));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('USER_READ')")
    public ApiResponse<UserDto> get(@PathVariable UUID id) {
        service.requireStaff(id);
        return ApiResponse.ok(service.get(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('USER_MANAGE')")
    public ApiResponse<UserDto> create(@Valid @RequestBody CreateUserRequest req) {
        service.requireStaffRoles(req.roleCodes());
        return ApiResponse.ok(service.create(req));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('USER_MANAGE')")
    public ApiResponse<UserDto> update(@PathVariable UUID id, @Valid @RequestBody UpdateUserRequest req) {
        service.requireStaff(id);
        return ApiResponse.ok(service.update(id, req));
    }

    @PutMapping("/{id}/roles")
    @PreAuthorize("hasAuthority('USER_MANAGE')")
    public ApiResponse<UserDto> roles(@PathVariable UUID id, @Valid @RequestBody RolesRequest req) {
        service.requireStaff(id);
        service.requireStaffRoles(req.roleCodes());
        return ApiResponse.ok(service.setRoles(id, req.roleCodes()));
    }

    @PostMapping("/{id}/status")
    @PreAuthorize("hasAuthority('USER_MANAGE')")
    public ApiResponse<UserDto> status(@PathVariable UUID id, @Valid @RequestBody StatusRequest req) {
        service.requireStaff(id);
        return ApiResponse.ok(service.setStatus(id, req.status()));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('USER_MANAGE')")
    public void delete(@PathVariable UUID id) {
        service.requireStaff(id);
        service.delete(id);
    }

    @PostMapping("/{id}/mfa/reset")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('USER_MANAGE')")
    public void resetMfa(@PathVariable UUID id) {
        service.requireStaff(id);
        service.resetMfa(id);
    }

    @PostMapping("/{id}/invite")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @PreAuthorize("hasAuthority('USER_MANAGE')")
    public void invite(@PathVariable UUID id) {
        service.requireStaff(id);
        service.resendInvite(id);
    }
}