package rw.lexora.identity.security;

import java.util.Set;
import org.springframework.stereotype.Component;
import rw.lexora.identity.domain.User;

/**
 * Decides who must use multi-factor authentication. Administrators and managing partners must; others may.
 * A required user who has not enrolled can sign in, but only to set up MFA: the request filter gives them no
 * roles or permissions until it is enabled.
 */
@Component
public class MfaPolicy {
    static final Set<String> REQUIRED_ROLES = Set.of("ADMINISTRATOR", "MANAGING_PARTNER");

    private final boolean enforced;

    public MfaPolicy(SecurityProperties props) {
        this.enforced = props.mfaEnforced();
    }

    public boolean isRequired(User u) {
        return enforced && u.getRoles().stream().anyMatch(r -> REQUIRED_ROLES.contains(r.getCode()));
    }

    public boolean mustEnrol(User u) {
        return isRequired(u) && !u.isMfaEnabled();
    }
}
