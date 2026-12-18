package rw.lexora.letters;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.audit.AuditService;
import rw.lexora.common.api.ApiException;
import rw.lexora.identity.security.CurrentUser;
import rw.lexora.letters.LetterDtos.*;

@Service
@Transactional
public class LetterTemplateService {
    private final JdbcTemplate jdbc;
    private final AuditService audit;

    public LetterTemplateService(JdbcTemplate jdbc, AuditService audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<Template> list(boolean includeInactive) {
        return jdbc.query("select id, name, description, body, active, updated_at from letter_templates"
                + (includeInactive ? "" : " where active") + " order by lower(name)", (rs, i) -> map(rs));
    }

    @Transactional(readOnly = true)
    public Template get(UUID id) {
        List<Template> t = jdbc.query("select id, name, description, body, active, updated_at from letter_templates where id = ?", (rs, i) -> map(rs), id);
        if (t.isEmpty()) throw ApiException.notFound("Template");
        return t.get(0);
    }

    public Template create(TemplateRequest req) {
        check(req);
        UUID id = UUID.randomUUID();
        try {
            jdbc.update("insert into letter_templates (id, name, description, body, active, created_by) values (?, ?, ?, ?, ?, ?)",
                    id, req.name().trim(), blank(req.description()), req.body(), req.active() == null || req.active(), CurrentUser.require().id());
        } catch (org.springframework.dao.DuplicateKeyException e) {
            throw ApiException.conflict("A template with this name already exists");
        }
        audit.record("LETTER_TEMPLATE_CREATED", "LETTER_TEMPLATE", id.toString(), Map.of("name", req.name().trim()));
        return get(id);
    }

    public Template update(UUID id, TemplateRequest req) {
        get(id);
        check(req);
        try {
            jdbc.update("update letter_templates set name = ?, description = ?, body = ?, active = ?, updated_at = now() where id = ?",
                    req.name().trim(), blank(req.description()), req.body(), req.active() == null || req.active(), id);
        } catch (org.springframework.dao.DuplicateKeyException e) {
            throw ApiException.conflict("A template with this name already exists");
        }
        audit.record("LETTER_TEMPLATE_UPDATED", "LETTER_TEMPLATE", id.toString(), Map.of("name", req.name().trim()));
        return get(id);
    }

    public List<Placeholder> placeholders() {
        return LetterRenderer.PLACEHOLDERS.entrySet().stream().sorted(Map.Entry.comparingByKey())
                .map(e -> new Placeholder(e.getKey(), e.getValue())).toList();
    }

    private static void check(TemplateRequest req) {
        List<String> bad = LetterRenderer.unknown(req.body());
        if (!bad.isEmpty()) {
            throw ApiException.badRequest("UNKNOWN_PLACEHOLDER", "These placeholders are not known: " + String.join(", ", bad.stream().map(b -> "{{" + b + "}}").toList()));
        }
    }

    private static String blank(String s) { return s == null || s.isBlank() ? null : s.trim(); }

    private static Template map(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Template(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4), rs.getBoolean(5), rs.getTimestamp(6).toInstant());
    }
}
