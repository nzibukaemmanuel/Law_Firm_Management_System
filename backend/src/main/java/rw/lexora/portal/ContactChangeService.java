package rw.lexora.portal;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.audit.AuditService;
import rw.lexora.common.api.ApiException;
import rw.lexora.identity.security.CurrentUser;
import rw.lexora.notification.NotificationService;

/**
 * Clients keep their own phone, email and address up to date, but the client record only changes when a member of staff
 * has seen the change and accepted it. Audit entries name the fields that changed, never the new values.
 */
@Service
@Transactional
public class ContactChangeService {
    public record Details(String phone, String email, String address, String city) {}

    public record Request(@Pattern(regexp = "^[+0-9 ()\\-]{7,30}$", message = "Phone number is not valid") String phone,
                          @Email @Size(max = 254) String email, @Size(max = 255) String address, @Size(max = 100) String city) {}

    public record Mine(Details current, Item pending) {}

    public record Item(UUID id, UUID clientId, String clientName, Details current, Details proposed, List<String> changes,
                       String status, String reviewNote, Instant createdAt) {}

    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final NotificationService notifications;

    public ContactChangeService(JdbcTemplate jdbc, AuditService audit, NotificationService notifications) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.notifications = notifications;
    }

    private static String clean(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private Details current(UUID clientId) {
        return jdbc.queryForObject("select phone, email, address, city from clients where id = ?",
                (rs, i) -> new Details(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)), clientId);
    }

    private static List<String> diff(Details a, Details b) {
        List<String> out = new ArrayList<>();
        if (!java.util.Objects.equals(a.phone(), b.phone())) out.add("phone");
        if (!java.util.Objects.equals(a.email() == null ? null : a.email().toLowerCase(), b.email() == null ? null : b.email().toLowerCase())) out.add("email");
        if (!java.util.Objects.equals(a.address(), b.address())) out.add("address");
        if (!java.util.Objects.equals(a.city(), b.city())) out.add("city");
        return out;
    }

    private static final String SELECT = """
            select c.id, c.client_id, coalesce(cl.company_name, trim(coalesce(cl.first_name,'') || ' ' || coalesce(cl.last_name,''))),
                   cl.phone, cl.email, cl.address, cl.city, c.phone, c.email, c.address, c.city, c.status, c.review_note, c.created_at
            from contact_changes c join clients cl on cl.id = c.client_id
            """;

    private static Item row(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        Details cur = new Details(rs.getString(4), rs.getString(5), rs.getString(6), rs.getString(7));
        Details prop = new Details(rs.getString(8), rs.getString(9), rs.getString(10), rs.getString(11));
        return new Item(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3), cur, prop, diff(cur, prop),
                rs.getString(12), rs.getString(13), rs.getTimestamp(14).toInstant());
    }

    // ---- client --------------------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public Mine mine(UUID clientId) {
        Item pending = jdbc.query(SELECT + " where c.client_id = ? and c.status = 'PENDING'", ContactChangeService::row, clientId)
                .stream().findFirst().orElse(null);
        return new Mine(current(clientId), pending);
    }

    public Item submit(UUID clientId, UUID userId, Request req) {
        Details proposed = new Details(clean(req.phone()), clean(req.email()), clean(req.address()), clean(req.city()));
        if (diff(current(clientId), proposed).isEmpty()) {
            throw ApiException.badRequest("NO_CHANGE", "Nothing is different from what the firm already has");
        }
        UUID id;
        try {
            id = jdbc.queryForObject("""
                    insert into contact_changes (client_id, requested_by, phone, email, address, city) values (?, ?, ?, ?, ?, ?) returning id
                    """, UUID.class, clientId, userId, proposed.phone(), proposed.email(), proposed.address(), proposed.city());
        } catch (DuplicateKeyException e) {
            throw new ApiException(HttpStatus.CONFLICT, "ALREADY_PENDING", "You already have a change waiting for the firm. Withdraw it first to send a new one.");
        }
        audit.record("CONTACT_CHANGE_REQUESTED", "CLIENT", clientId.toString(), Map.of("changeId", id.toString()));
        jdbc.query("""
                select distinct u.id from users u join user_roles ur on ur.user_id = u.id
                join role_permissions rp on rp.role_id = ur.role_id join permissions p on p.id = rp.permission_id
                where p.code = 'PORTAL_MANAGE' and u.status = 'ACTIVE'
                """, rs -> { notifications.create(rs.getObject(1, UUID.class), "CONTACT_CHANGE", "A client sent new contact details to review", "/portal-requests"); });
        return get(id);
    }

    public void withdraw(UUID clientId) {
        int n = jdbc.update("update contact_changes set status = 'WITHDRAWN' where client_id = ? and status = 'PENDING'", clientId);
        if (n == 0) throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "There is nothing to withdraw");
    }

    // ---- staff ---------------------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<Item> queue() {
        return jdbc.query(SELECT + " where c.status = 'PENDING' order by c.created_at limit 200", ContactChangeService::row);
    }

    public Item accept(UUID id) {
        Item item = pending(id);
        jdbc.update("update clients set phone = ?, email = ?, address = ?, city = ?, updated_at = now() where id = ?",
                item.proposed().phone(), item.proposed().email(), item.proposed().address(), item.proposed().city(), item.clientId());
        jdbc.update("update contact_changes set status = 'ACCEPTED', reviewed_by = ?, reviewed_at = now() where id = ?",
                CurrentUser.require().id(), id);
        audit.record("CONTACT_CHANGE_ACCEPTED", "CLIENT", item.clientId().toString(), Map.of("changeId", id.toString(), "fields", item.changes()));
        tellRequester(id, "The firm updated your contact details.");
        return get(id);
    }

    public Item reject(UUID id, String reason) {
        pending(id);
        jdbc.update("update contact_changes set status = 'REJECTED', reviewed_by = ?, reviewed_at = now(), review_note = ? where id = ?",
                CurrentUser.require().id(), reason.trim(), id);
        audit.record("CONTACT_CHANGE_REJECTED", "CLIENT", get(id).clientId().toString(), Map.of("changeId", id.toString()));
        tellRequester(id, "The firm could not apply your contact details. See the portal for the reason.");
        return get(id);
    }

    private Item pending(UUID id) {
        Item item = jdbc.query(SELECT + " where c.id = ?", ContactChangeService::row, id).stream().findFirst()
                .orElseThrow(() -> ApiException.notFound("Request"));
        if (!"PENDING".equals(item.status())) throw new ApiException(HttpStatus.CONFLICT, "NOT_PENDING", "This request has already been handled");
        return item;
    }

    private Item get(UUID id) {
        return jdbc.queryForObject(SELECT + " where c.id = ?", ContactChangeService::row, id);
    }

    private void tellRequester(UUID id, String title) {
        jdbc.query("select requested_by from contact_changes where id = ?", rs -> {
            notifications.create(rs.getObject(1, UUID.class), "CONTACT_CHANGE_ANSWERED", title, "/portal");
        }, id);
    }
}
