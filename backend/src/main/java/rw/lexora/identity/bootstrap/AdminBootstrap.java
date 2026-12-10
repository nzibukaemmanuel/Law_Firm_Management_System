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
 * Creates the first Administrator when the system has no users and BOOTSTRAP_ADMIN_* are provided.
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

    public AdminBootstrap(UserRepository users, RoleRepository roles, PasswordEncoder encoder, AuditService audit,
                          @Value("${lexora.bootstrap.admin-email:}") String email,
                          @Value("${lexora.bootstrap.admin-password:}") String password,
                          @Value("${lexora.bootstrap.admin-name:System Administrator}") String name) {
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
        if (users.count() > 0) return;
        if (email.isBlank() || password.isBlank()) {
            log.warn("No users exist and BOOTSTRAP_ADMIN_EMAIL / BOOTSTRAP_ADMIN_PASSWORD are not set: nobody can sign in yet");
            return;
        }
        PasswordPolicy.validate(password);
        User u = new User();
        u.setEmail(email.trim().toLowerCase());
        u.setFullName(name);
        u.setStatus(UserStatus.ACTIVE);
        u.setPasswordHash(encoder.encode(password));
        u.setRoles(Set.of(roles.findByCode("ADMINISTRATOR").orElseThrow()));
        users.save(u);
        audit.write(u.getId(), u.getEmail(), "BOOTSTRAP_ADMIN_CREATED", "USER", u.getId().toString(), "SUCCESS", Map.of());
        log.info("Bootstrap administrator created: {}", u.getEmail());
    }
}