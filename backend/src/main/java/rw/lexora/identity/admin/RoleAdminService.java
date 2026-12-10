package rw.lexora.identity.admin;

import java.util.*;
import java.util.stream.Collectors;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.audit.AuditService;
import rw.lexora.common.api.ApiException;
import rw.lexora.identity.admin.AdminDtos.*;
import rw.lexora.identity.domain.Permission;
import rw.lexora.identity.domain.Role;
import rw.lexora.identity.persistence.PermissionRepository;
import rw.lexora.identity.persistence.RoleRepository;

@Service
@Transactional
public class RoleAdminService {
    /** Permissions the Administrator role must always keep, so the system can never be locked out of administration. */
    private static final Set<String> ADMIN_PROTECTED = Set.of("USER_MANAGE", "ROLE_MANAGE");

    private final RoleRepository roles;
    private final PermissionRepository permissions;
    private final AuditService audit;

    public RoleAdminService(RoleRepository roles, PermissionRepository permissions, AuditService audit) {
        this.roles = roles;
        this.permissions = permissions;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<RoleDto> listRoles() {
        return roles.findAll(Sort.by("name")).stream().map(RoleDto::from).toList();
    }

    @Transactional(readOnly = true)
    public List<PermissionDto> listPermissions() {
        return permissions.findAll(Sort.by("module", "code")).stream().map(PermissionDto::from).toList();
    }

    public RoleDto create(CreateRoleRequest req) {
        if (roles.existsByCode(req.code())) {
            throw ApiException.conflict("A role with this code already exists");
        }
        Role r = new Role();
        r.setCode(req.code());
        r.setName(req.name().trim());
        r.setDescription(req.description());
        r.setSystemRole(false);
        roles.save(r);
        audit.record("ROLE_CREATED", "ROLE", r.getId().toString(), Map.of("code", r.getCode()));
        return RoleDto.from(r);
    }

    public RoleDto setPermissions(UUID roleId, List<String> codes) {
        Role role = roles.findById(roleId).orElseThrow(() -> ApiException.notFound("Role"));
        Set<String> wanted = new HashSet<>(codes);
        if ("ADMINISTRATOR".equals(role.getCode()) && !wanted.containsAll(ADMIN_PROTECTED)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PROTECTED_ROLE",
                    "The Administrator role must keep USER_MANAGE and ROLE_MANAGE");
        }
        List<Permission> found = permissions.findByCodeIn(wanted);
        if (found.size() != wanted.size()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "UNKNOWN_PERMISSION", "One or more permissions do not exist");
        }
        Set<String> before = role.getPermissions().stream().map(Permission::getCode).collect(Collectors.toCollection(TreeSet::new));
        Set<String> after = new TreeSet<>(wanted);
        role.setPermissions(new HashSet<>(found));
        Set<String> added = new TreeSet<>(after); added.removeAll(before);
        Set<String> removed = new TreeSet<>(before); removed.removeAll(after);
        audit.record("ROLE_PERMISSIONS_CHANGED", "ROLE", roleId.toString(),
                Map.of("role", role.getCode(), "added", added, "removed", removed));
        return RoleDto.from(role);
    }
}