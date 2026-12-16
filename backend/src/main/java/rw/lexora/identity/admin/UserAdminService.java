package rw.lexora.identity.admin;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.*;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.audit.AuditService;
import rw.lexora.common.api.ApiException;
import rw.lexora.identity.admin.AdminDtos.*;
import rw.lexora.identity.auth.PasswordTokenService;
import rw.lexora.identity.domain.Role;
import rw.lexora.identity.domain.User;
import rw.lexora.identity.domain.UserStatus;
import rw.lexora.identity.persistence.RefreshTokenRepository;
import rw.lexora.identity.persistence.RoleRepository;
import rw.lexora.identity.persistence.UserRepository;
import rw.lexora.identity.security.CurrentUser;

@Service
@Transactional
public class UserAdminService {
    private final UserRepository users;
    private final RoleRepository roles;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordTokenService passwordTokens;
    private final PasswordEncoder encoder;
    private final AuditService audit;
    private final rw.lexora.identity.auth.MfaRecoveryService recovery;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;
    private final org.springframework.transaction.PlatformTransactionManager txManager;
    @org.springframework.beans.factory.annotation.Value("${lexora.bootstrap.sole-administrator:false}") private boolean soleAdmin;
    @org.springframework.beans.factory.annotation.Value("${lexora.bootstrap.admin-email:}") private String ownerEmail;

    public UserAdminService(UserRepository users, RoleRepository roles, RefreshTokenRepository refreshTokens,
                            PasswordTokenService passwordTokens, PasswordEncoder encoder, AuditService audit,
                            rw.lexora.identity.auth.MfaRecoveryService recovery,
                            org.springframework.jdbc.core.JdbcTemplate jdbc,
                            org.springframework.transaction.PlatformTransactionManager txManager) {
        this.jdbc = jdbc;
        this.txManager = txManager;
        this.users = users;
        this.roles = roles;
        this.refreshTokens = refreshTokens;
        this.passwordTokens = passwordTokens;
        this.encoder = encoder;
        this.audit = audit;
        this.recovery = recovery;
    }

    @Transactional(readOnly = true)
    public Page<UserDto> list(String q, String status, int page, int size) {
        String pattern = "%" + (q == null ? "" : q.trim().toLowerCase().replace("%", "").replace("_", "")) + "%";
        String st = status == null ? "" : status.trim().toUpperCase();
        if (!st.isEmpty()) {
            try { UserStatus.valueOf(st); } catch (IllegalArgumentException e) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_STATUS", "Unknown status filter");
            }
        }
        var pageable = PageRequest.of(Math.max(0, page), Math.min(100, Math.max(1, size)), Sort.by("createdAt").descending());
        return users.search(pattern, st, pageable).map(UserDto::from);
    }

    @Transactional(readOnly = true)
    public UserDto get(UUID id) {
        return UserDto.from(find(id));
    }

    public UserDto create(CreateUserRequest req) {
        String email = req.email().trim().toLowerCase();
        if (users.existsByEmailIgnoreCase(email)) {
            throw ApiException.conflict("A user with this email already exists");
        }
        User u = new User();
        u.setEmail(email);
        u.setFullName(req.fullName().trim());
        u.setPhone(blankToNull(req.phone()));
        u.setStatus(UserStatus.PENDING);
        byte[] junk = new byte[32];
        new SecureRandom().nextBytes(junk);
        u.setPasswordHash(encoder.encode(Base64.getEncoder().encodeToString(junk))); // unusable until the invite is accepted
        u.setRoles(resolveRoles(req.roleCodes(), email));
        users.save(u);
        passwordTokens.sendInvite(u);
        audit.record("USER_CREATED", "USER", u.getId().toString(),
                Map.of("email", email, "roles", sorted(u.getRoles())));
        return UserDto.from(u);
    }

    public UserDto update(UUID id, UpdateUserRequest req) {
        User u = find(id);
        u.setFullName(req.fullName().trim());
        u.setPhone(blankToNull(req.phone()));
        audit.record("USER_UPDATED", "USER", id.toString(), null);
        return UserDto.from(u);
    }

    public UserDto setRoles(UUID id, List<String> codes) {
        User u = find(id);
        Set<Role> newRoles = resolveRoles(codes, u.getEmail());
        boolean hadAdmin = u.getRoles().stream().anyMatch(r -> "ADMINISTRATOR".equals(r.getCode()));
        boolean keepsAdmin = newRoles.stream().anyMatch(r -> "ADMINISTRATOR".equals(r.getCode()));
        if (id.equals(CurrentUser.require().id()) && hadAdmin && !keepsAdmin) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SELF_LOCKOUT", "You cannot remove your own Administrator role");
        }
        List<String> before = sorted(u.getRoles());
        u.setRoles(newRoles);
        audit.record("USER_ROLES_CHANGED", "USER", id.toString(), Map.of("before", before, "after", sorted(newRoles)));
        return UserDto.from(u);
    }

    public UserDto setStatus(UUID id, StatusChange change) {
        User u = find(id);
        if (id.equals(CurrentUser.require().id()) && change == StatusChange.DISABLED) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SELF_LOCKOUT", "You cannot disable your own account");
        }
        UserStatus before = u.getStatus();
        if (change == StatusChange.DISABLED) {
            u.setStatus(UserStatus.DISABLED);
            refreshTokens.revokeAllForUser(id, Instant.now());
        } else {
            u.setStatus(before == UserStatus.PENDING ? UserStatus.PENDING : UserStatus.ACTIVE);
            u.setFailedLoginAttempts(0);
            u.setLockedUntil(null);
        }
        audit.record("USER_STATUS_CHANGED", "USER", id.toString(),
                Map.of("before", before.name(), "after", u.getStatus().name()));
        return UserDto.from(u);
    }

    /**
     * Permanently removes an account that has never done anything (for example one created by mistake). A user who
     * appears in other records (matters, documents, time entries ...) cannot be deleted; disable that account instead.
     */
    public void delete(UUID id) {
        User u = find(id);
        if (id.equals(CurrentUser.require().id())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SELF_LOCKOUT", "You cannot delete your own account");
        }
        boolean isAdmin = u.getRoles().stream().anyMatch(r -> "ADMINISTRATOR".equals(r.getCode()));
        if (isAdmin && u.getStatus() == UserStatus.ACTIVE) {
            Integer others = jdbc.queryForObject("""
                    select count(*) from users x join user_roles ur on ur.user_id = x.id join roles r on r.id = ur.role_id
                    where r.code = 'ADMINISTRATOR' and x.status = 'ACTIVE' and x.id <> ?""", Integer.class, id);
            if (others == null || others == 0) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "LAST_ADMINISTRATOR", "The last active administrator cannot be deleted");
            }
        }
        String email = u.getEmail();
        var tx = new org.springframework.transaction.support.TransactionTemplate(txManager);
        tx.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        try {
            tx.executeWithoutResult(s -> {
                jdbc.update("delete from refresh_tokens where user_id = ?", id);
                jdbc.update("delete from users where id = ?", id);
            });
        } catch (org.springframework.dao.DataIntegrityViolationException e) {
            throw new ApiException(HttpStatus.CONFLICT, "USER_HAS_HISTORY",
                    "This user appears in existing records and cannot be deleted. Disable the account instead.");
        }
        audit.record("USER_DELETED", "USER", id.toString(), Map.of("email", email));
    }

    public void resetMfa(UUID id) {
        User u = find(id);
        u.setMfaEnabled(false);
        u.setMfaSecretEncrypted(null);
        recovery.clear(id);
        refreshTokens.revokeAllForUser(id, Instant.now());
        audit.record("MFA_RESET", "USER", id.toString(), null);
    }

    public void resendInvite(UUID id) {
        User u = find(id);
        if (u.getStatus() != UserStatus.PENDING) {
            throw ApiException.conflict("Only accounts awaiting activation can be re-invited");
        }
        passwordTokens.sendInvite(u);
        audit.record("USER_INVITE_RESENT", "USER", id.toString(), null);
    }

    /** Role code of client portal accounts. They belong to a client and are managed from the client's page. */
    public static final String CLIENT_ROLE = "CLIENT";

    /**
     * For the staff Users screens: a client portal account is not found here (it has its own place under the client).
     * The portal code itself calls the other methods directly.
     */
    @Transactional(readOnly = true)
    public void requireStaff(UUID id) {
        if (find(id).getRoles().stream().anyMatch(r -> CLIENT_ROLE.equals(r.getCode()))) throw ApiException.notFound("User");
    }

    /** The Users screens give staff roles only; portal access is granted from a client's page. */
    public void requireStaffRoles(Collection<String> codes) {
        if (codes != null && codes.contains(CLIENT_ROLE)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "CLIENT_ROLE_NOT_ALLOWED",
                    "Client portal accounts are created from the client's page, not here");
        }
    }

    private User find(UUID id) {
        return users.findById(id).orElseThrow(() -> ApiException.notFound("User"));
    }

    private Set<Role> resolveRoles(Collection<String> codes, String targetEmail) {
        Set<String> wanted = new HashSet<>(codes);
        if (soleAdmin && !ownerEmail.isBlank() && wanted.contains("ADMINISTRATOR") && !ownerEmail.trim().equalsIgnoreCase(targetEmail)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ADMIN_RESERVED", "Only the system owner holds the Administrator role");
        }
        List<Role> found = roles.findByCodeIn(wanted);
        if (found.size() != wanted.size()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "UNKNOWN_ROLE", "One or more roles do not exist");
        }
        return new HashSet<>(found);
    }

    private static List<String> sorted(Collection<Role> rs) {
        return rs.stream().map(Role::getCode).sorted().toList();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}