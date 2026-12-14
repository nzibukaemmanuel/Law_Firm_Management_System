package rw.lexora.identity.security;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Makes each TOTP time step usable once per user, so a code that was observed cannot be replayed. */
@Component
public class TotpReplayGuard {
    private final JdbcTemplate jdbc;

    public TotpReplayGuard(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Atomically claims the step; false when it (or a later one) was already used. */
    public boolean claim(UUID userId, long step) {
        return jdbc.update("UPDATE users SET mfa_last_step = ? WHERE id = ? AND (mfa_last_step IS NULL OR mfa_last_step < ?)",
                step, userId, step) == 1;
    }
}
