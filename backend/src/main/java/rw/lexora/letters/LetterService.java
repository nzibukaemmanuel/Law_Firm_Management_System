package rw.lexora.letters;

import java.io.IOException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.audit.AuditService;
import rw.lexora.common.api.ApiException;
import rw.lexora.documents.DocumentDtos.Confidentiality;
import rw.lexora.documents.DocumentDtos.DocumentDetail;
import rw.lexora.documents.DocumentService;
import rw.lexora.firm.FirmProfile;
import rw.lexora.firm.FirmProfileService;
import rw.lexora.identity.security.CurrentUser;
import rw.lexora.letters.LetterDtos.*;
import rw.lexora.matters.MatterAccessService;

/** Fills a template from a matter and saves the result as a PDF document on that matter. */
@Service
@Transactional
public class LetterService {
    private static final ZoneId FIRM_ZONE = ZoneId.of("Africa/Kigali");

    private final JdbcTemplate jdbc;
    private final LetterTemplateService templates;
    private final MatterAccessService access;
    private final DocumentService documents;
    private final FirmProfileService firm;
    private final AuditService audit;

    public LetterService(JdbcTemplate jdbc, LetterTemplateService templates, MatterAccessService access,
                         DocumentService documents, FirmProfileService firm, AuditService audit) {
        this.jdbc = jdbc;
        this.templates = templates;
        this.access = access;
        this.documents = documents;
        this.firm = firm;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public Preview preview(UUID matterId, LetterRequest req) {
        access.requireReadable(matterId);
        return build(matterId, req);
    }

    public DocumentDetail generate(UUID matterId, LetterRequest req) {
        access.requireWritable(matterId);
        Preview p = build(matterId, req);
        byte[] pdf;
        try {
            pdf = LetterPdf.build(p.title(), letterhead(firm.get()), p.text());
        } catch (IOException e) {
            throw new IllegalStateException("Could not build the letter", e);
        }
        String file = p.title().replaceAll("[^A-Za-z0-9 _.-]", "").trim().replace(' ', '_') + ".pdf";
        DocumentDetail d = documents.upload(new BytesFile(file, "application/pdf", pdf), p.title(), matterId, null, null,
                Confidentiality.INTERNAL, "Created from the letter template " + templates.get(req.templateId()).name());
        audit.record("LETTER_CREATED", "MATTER", matterId.toString(), Map.of("template", req.templateId().toString(), "documentId", d.id().toString()));
        return d;
    }

    private Preview build(UUID matterId, LetterRequest req) {
        Template t = templates.get(req.templateId());
        if (!t.active()) throw ApiException.conflict("This template is switched off");
        Map<String, String> v = values(matterId);
        String text = LetterRenderer.render(t.body(), v);
        List<String> missing = LetterRenderer.PLACEHOLDERS.keySet().stream()
                .filter(k -> t.body().matches("(?s).*\\{\\{\\s*" + java.util.regex.Pattern.quote(k) + "\\s*}}.*") && (v.get(k) == null || v.get(k).isBlank()))
                .sorted().toList();
        String title = req.title() == null || req.title().isBlank() ? t.name() + " - " + v.get("matter.reference") : req.title().trim();
        return new Preview(title, text, missing);
    }

    private static List<String> letterhead(FirmProfile f) {
        List<String> l = new java.util.ArrayList<>();
        l.add(f.name());
        l.addAll(f.lines());
        return l;
    }

    private Map<String, String> values(UUID matterId) {
        Map<String, String> v = new HashMap<>();
        jdbc.query("""
                select m.reference, m.title, m.court, m.case_number, c.reference,
                       coalesce(c.company_name, trim(coalesce(c.first_name,'') || ' ' || coalesce(c.last_name,'')))
                from matters m join clients c on c.id = m.client_id where m.id = ?
                """, rs -> {
            v.put("matter.reference", rs.getString(1));
            v.put("matter.title", rs.getString(2));
            v.put("matter.court", rs.getString(3));
            v.put("matter.caseNumber", rs.getString(4));
            v.put("client.reference", rs.getString(5));
            v.put("client.name", rs.getString(6));
        }, matterId);
        v.put("lead.name", jdbc.query("select u.full_name from matter_assignments a join users u on u.id = a.user_id where a.matter_id = ? and a.role = 'LEAD'",
                rs -> rs.next() ? rs.getString(1) : null, matterId));
        v.put("me.name", jdbc.queryForObject("select full_name from users where id = ?", String.class, CurrentUser.require().id()));
        v.put("today", LocalDate.now(FIRM_ZONE).format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH)));
        FirmProfile f = firm.get();
        v.put("firm.name", f.name());
        v.put("firm.address", String.join(", ", java.util.Arrays.stream(f.address().split("\\r?\\n")).filter(s -> !s.isBlank()).map(String::trim).toList()));
        v.put("firm.phone", f.phone());
        v.put("firm.email", f.email());
        return v;
    }
}
