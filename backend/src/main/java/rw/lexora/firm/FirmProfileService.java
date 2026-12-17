package rw.lexora.firm;

import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.audit.AuditService;
import rw.lexora.common.api.ApiException;

/** Reads and saves the firm's details (kept in system_settings). The name falls back to FIRM_NAME, then to LEXORA. */
@Service
public class FirmProfileService {
    private static final String[] KEYS = {"firm.name", "firm.address", "firm.phone", "firm.email", "firm.vat"};

    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final String defaultName;

    public FirmProfileService(JdbcTemplate jdbc, AuditService audit, @Value("${lexora.firm-name:LEXORA}") String defaultName) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.defaultName = defaultName == null || defaultName.isBlank() ? "LEXORA" : defaultName.trim();
    }

    @Transactional(readOnly = true)
    public FirmProfile get() {
        Map<String, String> m = new java.util.HashMap<>();
        jdbc.query("select key, value from system_settings where key like 'firm.%'", rs -> { m.put(rs.getString(1), rs.getString(2)); });
        String name = m.getOrDefault("firm.name", "").trim();
        return new FirmProfile(name.isEmpty() ? defaultName : name, m.getOrDefault("firm.address", ""), m.getOrDefault("firm.phone", ""),
                m.getOrDefault("firm.email", ""), m.getOrDefault("firm.vat", ""));
    }

    @Transactional
    public FirmProfile save(FirmProfile p) {
        String name = clean(p.name(), 150);
        if (name.isEmpty()) throw ApiException.badRequest("NAME_REQUIRED", "Enter the firm's name");
        String email = clean(p.email(), 150);
        if (!email.isEmpty() && !email.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) throw ApiException.badRequest("INVALID_EMAIL", "Enter a valid email address");
        String[] values = {name, clean(p.address(), 400), clean(p.phone(), 40), email, clean(p.vatNumber(), 40)};
        for (int i = 0; i < KEYS.length; i++) {
            jdbc.update("""
                    insert into system_settings (key, value, description, updated_at) values (?, ?, 'Firm profile', now())
                    on conflict (key) do update set value = excluded.value, updated_at = now()
                    """, KEYS[i], values[i]);
        }
        audit.record("FIRM_PROFILE_CHANGED", "SETTINGS", "firm", Map.of("name", name));
        return get();
    }

    private static String clean(String s, int max) {
        String t = s == null ? "" : s.replace("\r\n", "\n").trim();
        if (t.length() > max) throw ApiException.badRequest("TOO_LONG", "That text is too long");
        return t;
    }
}
