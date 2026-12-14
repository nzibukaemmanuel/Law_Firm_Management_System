package rw.lexora.identity.auth;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import rw.lexora.identity.security.Hashing;

/** One-time recovery codes for a user who has lost their authenticator. Only hashes are stored. */
@Service
public class MfaRecoveryService {
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    static final int COUNT = 8;

    private final JdbcTemplate jdbc;
    private final SecureRandom random = new SecureRandom();

    public MfaRecoveryService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Replaces any existing codes and returns the new ones. This is the only time they can be seen. */
    public List<String> generate(UUID userId) {
        jdbc.update("delete from mfa_recovery_codes where user_id = ?", userId);
        List<String> codes = new ArrayList<>();
        for (int i = 0; i < COUNT; i++) {
            StringBuilder sb = new StringBuilder();
            for (int j = 0; j < 10; j++) sb.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
            String code = sb.substring(0, 5) + "-" + sb.substring(5);
            codes.add(code);
            jdbc.update("insert into mfa_recovery_codes (user_id, code_hash) values (?, ?)", userId, hash(code));
        }
        return codes;
    }

    /** @return true if the code was valid and has now been used up */
    public boolean consume(UUID userId, String code) {
        return jdbc.update("update mfa_recovery_codes set used_at = now() where user_id = ? and code_hash = ? and used_at is null",
                userId, hash(code)) == 1;
    }

    public void clear(UUID userId) {
        jdbc.update("delete from mfa_recovery_codes where user_id = ?", userId);
    }

    private static String hash(String code) {
        return Hashing.sha256Hex(code.trim().toUpperCase().replace("-", "").replace(" ", ""));
    }
}
