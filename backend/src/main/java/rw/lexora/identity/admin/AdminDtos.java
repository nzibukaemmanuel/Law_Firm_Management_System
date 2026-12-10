package rw.lexora.identity.admin;

import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import rw.lexora.identity.domain.Permission;
import rw.lexora.identity.domain.Role;
import rw.lexora.identity.domain.User;

public final class AdminDtos {
    private AdminDtos() {}

    public record UserDto(UUID id, String email, String fullName, String phone, String status, boolean mfaEnabled,
                          List<String> roles, Instant lastLoginAt, Instant lockedUntil, Instant createdAt) {
        public static UserDto from(User u) {
            return new UserDto(u.getId(), u.getEmail(), u.getFullName(), u.getPhone(), u.getStatus().name(),
                    u.isMfaEnabled(), u.getRoles().stream().map(Role::getCode).sorted().toList(), u.getLastLoginAt(),
                    u.getLockedUntil(), u.getCreatedAt());
        }
    }

    public record CreateUserRequest(@NotBlank @Email @Size(max = 254) String email,
                                    @NotBlank @Size(max = 150) String fullName,
                                    @Size(max = 30) String phone,
                                    @NotEmpty List<@NotBlank String> roleCodes) {}

    public record UpdateUserRequest(@NotBlank @Size(max = 150) String fullName, @Size(max = 30) String phone) {}

    public record RolesRequest(@NotEmpty List<@NotBlank String> roleCodes) {}

    public record StatusRequest(@NotNull StatusChange status) {}

    public enum StatusChange { ACTIVE, DISABLED }

    public record RoleDto(UUID id, String code, String name, String description, boolean systemRole,
                          List<String> permissions) {
        public static RoleDto from(Role r) {
            return new RoleDto(r.getId(), r.getCode(), r.getName(), r.getDescription(), r.isSystemRole(),
                    r.getPermissions().stream().map(Permission::getCode).sorted().toList());
        }
    }

    public record PermissionDto(String code, String module, String description) {
        public static PermissionDto from(Permission p) {
            return new PermissionDto(p.getCode(), p.getModule(), p.getDescription());
        }
    }

    public record CreateRoleRequest(@NotBlank @Pattern(regexp = "^[A-Z][A-Z0-9_]{2,59}$",
            message = "Use 3-60 upper-case letters, digits or underscores") String code,
                                    @NotBlank @Size(max = 100) String name,
                                    @Size(max = 255) String description) {}

    public record PermissionsRequest(@NotNull List<@NotBlank String> permissionCodes) {}
}