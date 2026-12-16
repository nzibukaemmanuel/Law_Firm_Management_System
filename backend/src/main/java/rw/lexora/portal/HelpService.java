package rw.lexora.portal;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.audit.AuditService;
import rw.lexora.identity.security.CurrentUser;

/** The firm's contact card for the portal Help page, and the client's own lawyers. */
@Service
@Transactional
public class HelpService {
    public record Card(String phone, String email, String address, String hours, String urgentNote) {}

    public record CardRequest(@Pattern(regexp = "^$|^[+0-9 ()\\-]{7,40}$", message = "Phone number is not valid") String phone,
                              @Email @Size(max = 254) String email, @Size(max = 300) String address,
                              @Size(max = 200) String hours, @Size(max = 300) String urgentNote) {}

    public record Lawyer(String name, String email, String matterReference) {}

    public record Help(Card card, List<Lawyer> lawyers) {}

    private final JdbcTemplate jdbc;
    private final AuditService audit;

    public HelpService(JdbcTemplate jdbc, AuditService audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public Card card() {
        return jdbc.queryForObject("select phone, email, address, hours, urgent_note from firm_contact where id = 1",
                (rs, i) -> new Card(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5)));
    }

    public Card update(CardRequest r) {
        jdbc.update("update firm_contact set phone = ?, email = ?, address = ?, hours = ?, urgent_note = ?, updated_by = ?, updated_at = now() where id = 1",
                blank(r.phone()), blank(r.email()), blank(r.address()), blank(r.hours()), blank(r.urgentNote()), CurrentUser.require().id());
        audit.record("FIRM_CONTACT_UPDATED", "FIRM_CONTACT", "1", Map.of());
        return card();
    }

    /** The lead lawyer on each of the client's matters that is still open. */
    @Transactional(readOnly = true)
    public Help forClient(UUID clientId) {
        List<Lawyer> lawyers = jdbc.query("""
                select u.full_name, u.email, m.reference from matters m
                join matter_assignments a on a.matter_id = m.id and a.role = 'LEAD' join users u on u.id = a.user_id
                where m.client_id = ? and m.status not in ('CLOSED','ARCHIVED') and u.status = 'ACTIVE' order by m.opened_on desc
                """, (rs, i) -> new Lawyer(rs.getString(1), rs.getString(2), rs.getString(3)), clientId);
        return new Help(card(), lawyers);
    }

    private static String blank(String s) { return s == null || s.isBlank() ? null : s.trim(); }
}
