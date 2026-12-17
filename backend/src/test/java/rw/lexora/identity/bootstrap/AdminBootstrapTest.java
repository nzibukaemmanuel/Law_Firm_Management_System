package rw.lexora.identity.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import rw.lexora.audit.AuditService;
import rw.lexora.identity.domain.Role;
import rw.lexora.identity.domain.User;
import rw.lexora.identity.domain.UserStatus;
import rw.lexora.identity.persistence.RoleRepository;
import rw.lexora.identity.persistence.UserRepository;

class AdminBootstrapTest {
    static final String PW = "Str0ngPassw0rd!";
    UserRepository users = mock(UserRepository.class);
    RoleRepository roles = mock(RoleRepository.class);
    org.springframework.transaction.PlatformTransactionManager txm = mock(org.springframework.transaction.PlatformTransactionManager.class);
    AuditService audit = mock(AuditService.class);
    PasswordEncoder encoder = new BCryptPasswordEncoder(4);
    Role admin = new Role();

    @BeforeEach
    void setUp() {
        when(roles.findByCode("ADMINISTRATOR")).thenReturn(Optional.of(admin));
        when(users.save(any(User.class))).thenAnswer(i -> {
            User u = i.getArgument(0);
            if (u.getId() == null) u.setId(java.util.UUID.randomUUID());
            return u;
        });
    }

    AdminBootstrap boot(boolean sync) {
        return new AdminBootstrap(users, roles, encoder, audit, "Boss@Firm.example", PW, "Boss", sync, "jdbc:test", false, txm);
    }

    User damaged() {
        User u = new User();
        u.setId(java.util.UUID.randomUUID());
        u.setEmail("boss@firm.example");
        u.setStatus(UserStatus.DISABLED);
        u.setFailedLoginAttempts(9);
        u.setLockedUntil(Instant.now().plusSeconds(3600));
        u.setPasswordHash(encoder.encode("SomethingElse1!"));
        u.setRoles(Set.of());
        return u;
    }

    @Test
    void createsTheAccountWhenMissingEvenIfOtherUsersExist() throws Exception {
        when(users.findByEmailIgnoreCase("boss@firm.example")).thenReturn(Optional.empty());
        when(users.count()).thenReturn(7L);
        boot(false).run(null);
        verify(users).save(any(User.class));
    }

    @Test
    void repairsADisabledLockedAccountWithoutTouchingThePassword() throws Exception {
        User u = damaged();
        String hash = u.getPasswordHash();
        when(users.findByEmailIgnoreCase("boss@firm.example")).thenReturn(Optional.of(u));
        boot(false).run(null);
        assertThat(u.getStatus()).isEqualTo(UserStatus.ACTIVE);
        assertThat(u.getLockedUntil()).isNull();
        assertThat(u.getFailedLoginAttempts()).isZero();
        assertThat(u.getRoles()).containsExactly(admin);
        assertThat(u.getPasswordHash()).isEqualTo(hash);
    }

    @Test
    void resetsThePasswordOnlyWhenSyncIsOn() throws Exception {
        User u = damaged();
        when(users.findByEmailIgnoreCase("boss@firm.example")).thenReturn(Optional.of(u));
        boot(true).run(null);
        assertThat(encoder.matches(PW, u.getPasswordHash())).isTrue();
    }

    @Test
    void soleAdministratorRemovesTheRoleFromEveryoneElse() throws Exception {
        User boss = damaged();
        User other = new User();
        other.setId(java.util.UUID.randomUUID());
        other.setEmail("other@firm.example");
        other.setRoles(new java.util.HashSet<>(Set.of(admin)));
        admin.setCode("ADMINISTRATOR");
        when(users.findByEmailIgnoreCase("boss@firm.example")).thenReturn(Optional.of(boss));
        when(users.findAll()).thenReturn(java.util.List.of(boss, other));
        when(users.findById(other.getId())).thenReturn(Optional.of(other));
        new AdminBootstrap(users, roles, encoder, audit, "Boss@Firm.example", PW, "Boss", false, "jdbc:test", true, txm).run(null);
        assertThat(other.getRoles()).isEmpty();
        assertThat(boss.getRoles()).containsExactly(admin);
    }

    @Test
    void aProblemWithAnotherAccountNeverStopsTheOwnerBeingCreated() throws Exception {
        User other = new User();
        other.setId(java.util.UUID.randomUUID());
        other.setEmail("other@firm.example");
        admin.setCode("ADMINISTRATOR");
        other.setRoles(new java.util.HashSet<>(Set.of(admin)));
        when(users.findByEmailIgnoreCase("boss@firm.example")).thenReturn(Optional.empty());
        when(users.findAll()).thenReturn(java.util.List.of(other));
        when(users.findById(other.getId())).thenThrow(new IllegalStateException("boom"));
        new AdminBootstrap(users, roles, encoder, audit, "Boss@Firm.example", PW, "Boss", false, "jdbc:test", true, txm).run(null);
        verify(users).save(argThat((User u) -> "boss@firm.example".equals(u.getEmail())));
    }

    @Test
    void doesNothingWithoutConfiguration() throws Exception {
        new AdminBootstrap(users, roles, encoder, audit, "", "", "x", false, "", false, txm).run(null);
        verify(users, never()).save(any());
    }
}
