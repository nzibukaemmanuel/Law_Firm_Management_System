package rw.lexora.identity.bootstrap;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.audit.AuditService;
import rw.lexora.identity.domain.User;
import rw.lexora.identity.domain.UserStatus;
import rw.lexora.identity.persistence.RoleRepository;
import rw.lexora.identity.persistence.UserRepository;

/**
 * DEVELOPMENT ONLY. Creates one test account per role with a random password and writes the list to a local,
 * git-ignored file. Off unless lexora.dev-seed.enabled=true, and it refuses to run under the prod profile.
 * Never creates fixed or guessable passwords; existing accounts are left alone.
 */
@Component
@ConditionalOnProperty(name = "lexora.dev-seed.enabled", havingValue = "true")
public class DevUserSeeder implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(DevUserSeeder.class);
    private static final String[][] ACCOUNTS = {
            {"MANAGING_PARTNER", "Dev Managing Partner", "managing.partner@lexora.example"},
            {"ADMINISTRATOR", "Dev Administrator", "administrator@lexora.example"},
            {"LAWYER", "Dev Lawyer", "lawyer@lexora.example"},
            {"RECEPTIONIST", "Dev Receptionist", "receptionist@lexora.example"},
            {"ACCOUNTANT", "Dev Accountant", "accountant@lexora.example"},
    };

    private final UserRepository users;
    private final RoleRepository roles;
    private final PasswordEncoder encoder;
    private final AuditService audit;
    private final Environment env;
    private final String credentialsFile;
    private final SecureRandom random = new SecureRandom();

    public DevUserSeeder(UserRepository users, RoleRepository roles, PasswordEncoder encoder, AuditService audit,
                         Environment env, @Value("${lexora.dev-seed.credentials-file:dev-credentials.txt}") String file) {
        this.users = users;
        this.roles = roles;
        this.encoder = encoder;
        this.audit = audit;
        this.env = env;
        this.credentialsFile = file;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) throws Exception {
        if (env.acceptsProfiles(Profiles.of("prod"))) {
            throw new IllegalStateException("lexora.dev-seed.enabled must never be set in production");
        }
        List<String> lines = new ArrayList<>();
        for (String[] a : ACCOUNTS) {
            if (users.findByEmailIgnoreCase(a[2]).isPresent()) continue;
            String password = newPassword();
            User u = new User();
            u.setEmail(a[2]);
            u.setFullName(a[1]);
            u.setStatus(UserStatus.ACTIVE);
            u.setPasswordHash(encoder.encode(password));
            u.setRoles(Set.of(roles.findByCode(a[0]).orElseThrow()));
            users.save(u);
            audit.write(u.getId(), u.getEmail(), "DEV_USER_SEEDED", "USER", u.getId().toString(), "SUCCESS", Map.of("role", a[0]));
            lines.add(String.format("%-17s %-34s %s", a[0], a[2], password));
        }
        if (!lines.isEmpty()) {
            Path file = Path.of(credentialsFile);
            String header = Files.exists(file) ? "" : "LEXORA development accounts (local only, do not share or commit)\n"
                    + "ROLE              EMAIL                              PASSWORD\n";
            Files.writeString(file, header + String.join("\n", lines) + "\n", StandardCharsets.UTF_8,
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
            log.info("Dev seeder created {} account(s); logins written to {}", lines.size(), file.toAbsolutePath());
        }
    }

    private String newPassword() {
        String upper = "ABCDEFGHJKLMNPQRSTUVWXYZ", lower = "abcdefghijkmnpqrstuvwxyz", digits = "23456789";
        String all = upper + lower + digits;
        StringBuilder sb = new StringBuilder();
        sb.append(upper.charAt(random.nextInt(upper.length()))).append(lower.charAt(random.nextInt(lower.length())))
                .append(digits.charAt(random.nextInt(digits.length())));
        while (sb.length() < 16) sb.append(all.charAt(random.nextInt(all.length())));
        return sb.toString();
    }
}
