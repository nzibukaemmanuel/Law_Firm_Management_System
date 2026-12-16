package rw.lexora.identity.bootstrap;

import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.audit.AuditService;
import rw.lexora.identity.auth.PasswordPolicy;
import rw.lexora.identity.domain.User;
import rw.lexora.identity.domain.UserStatus;
import rw.lexora.identity.persistence.RoleRepository;
import rw.lexora.identity.persistence.UserRepository;

/**
 * Makes sure the Administrator named by BOOTSTRAP_ADMIN_* exists and can sign in, on every start: created if missing,
 * re-activated, unlocked and given the role if damaged. The password is only reset when BOOTSTRAP_ADMIN_SYNC_PASSWORD=true.
 * No default credentials exist in the code or the database.
 */
@Component
public class AdminBootstrap implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);

    private final UserRepository users;
    private final RoleRepository roles;
    private final PasswordEncoder encoder;
    private final AuditService audit;
    private final String email;
    private final String password;
    private final String name;
    private final boolean syncPassword;
    private final String dbUrl;
    private final boolean soleAdmin;

    public AdminBootstrap(UserRepository users, RoleRepository roles, PasswordEncoder encoder, AuditService audit,
                          @Value("${lexora.bootstrap.admin-email:}") String email,
                          @Value("${lexora.bootstrap.admin-password:}") String password,
                          @Value("${lexora.bootstrap.admin-name:System Administrator}") String name,
                          @Value("${lexora.bootstrap.sync-password:false}") boolean syncPassword,
                          @Value("${spring.datasource.url:}") String dbUrl,
                          @Value("${lexora.bootstrap.sole-administrator:false}") boolean soleAdmin) {
        this.soleAdmin = soleAdmin;
        this.syncPassword = syncPassword;
        this.dbUrl = dbUrl;
        this.users = users;
        this.roles = roles;
        this.encoder = encoder;
        this.audit = audit;
        this.email = email;
        this.password = password;
        this.name = name;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        ensure();
        if (soleAdmin && !email.isBlank() && !password.isBlank()) enforceSole();
    }

    /** With BOOTSTRAP_SOLE_ADMINISTRATOR=true, nobody else keeps the Administrator role: the configured person grants every other role. */
    private void enforceSole() {
        String owner = email.trim().toLowerCase();
        for (User u : users.findAll()) {
            if (u.getEmail().equalsIgnoreCase(owner) || u.getRoles() == null) continue;
            if (u.getRoles().stream().noneMatch(r -> "ADMINISTRATOR".equals(r.getCode()))) continue;
            u.setRoles(new java.util.HashSet<>(u.getRoles().stream().filter(r -> !"ADMINISTRATOR".equals(r.getCode())).toList()));
            users.save(u);
            audit.write(u.getId(), u.getEmail(), "ADMIN_ROLE_REMOVED_SOLE_ADMINISTRATOR", "USER", u.getId().toString(), "SUCCESS", Map.of());
            log.info("Administrator role removed from {} (sole administrator is on)", u.getEmail());
        }
    }

    private void ensure() {
        log.info("Accounts are read from the database {} ({} users)", dbUrl, users.count());
        if (email.isBlank() || password.isBlank()) {
            if (users.count() == 0) {
                log.warn("No users exist and BOOTSTRAP_ADMIN_EMAIL / BOOTSTRAP_ADMIN_PASSWORD are not set: nobody can sign in yet");
            }
            return;
        }
        String address = email.trim().toLowerCase();
        var existing = users.findByEmailIgnoreCase(address);
        if (existing.isEmpty()) {
            PasswordPolicy.validate(password);
            User u = new User();
            u.setEmail(address);
            u.setFullName(name);
            u.setStatus(UserStatus.ACTIVE);
            u.setPasswordHash(encoder.encode(password));
            u.setRoles(Set.of(roles.findByCode("ADMINISTRATOR").orElseThrow()));
            users.save(u);
            audit.write(u.getId(), u.getEmail(), "BOOTSTRAP_ADMIN_CREATED", "USER", u.getId().toString(), "SUCCESS", Map.of());
            log.info("Bootstrap administrator created: {}", u.getEmail());
            return;
        }
        // The configured account exists: make sure it can actually sign in. A person's chosen password is
        // kept unless BOOTSTRAP_ADMIN_SYNC_PASSWORD=true (development convenience).
        User u = existing.get();
        boolean changed = false;
        if (u.getStatus() != UserStatus.ACTIVE) { u.setStatus(UserStatus.ACTIVE); changed = true; }
        if (u.getFailedLoginAttempts() != 0 || u.getLockedUntil() != null) {
            u.setFailedLoginAttempts(0);
            u.setLockedUntil(null);
            changed = true;
        }
        if (u.getRoles() == null || u.getRoles().isEmpty()) {
            u.setRoles(Set.of(roles.findByCode("ADMINISTRATOR").orElseThrow()));
            changed = true;
        }
        if (syncPassword && !encoder.matches(password, u.getPasswordHash())) {
            PasswordPolicy.validate(password);
            u.setPasswordHash(encoder.encode(password));
            changed = true;
        }
        if (changed) {
            users.save(u);
            audit.write(u.getId(), u.getEmail(), "BOOTSTRAP_ADMIN_REPAIRED", "USER", u.getId().toString(), "SUCCESS", Map.of());
            log.info("Bootstrap administrator repaired so it can sign in: {}", u.getEmail());
        }
    }
}
