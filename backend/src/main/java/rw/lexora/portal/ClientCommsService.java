package rw.lexora.portal;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.audit.AuditService;
import rw.lexora.common.api.ApiException;
import rw.lexora.identity.admin.AdminDtos.CreateUserRequest;
import rw.lexora.identity.admin.AdminDtos.StatusChange;
import rw.lexora.identity.admin.UserAdminService;
import rw.lexora.identity.security.CurrentUser;
import rw.lexora.matters.MatterAccessService;
import rw.lexora.notification.NotificationService;
import rw.lexora.portal.PortalDtos.*;

/**
 * Staff side of client communication: portal accounts, secure messages and the communication log.
 * A message or log entry that names a matter must be for the same client and a matter the staff member may read;
 * messages tied to matters the caller cannot read are hidden from them.
 */
@Service
@Transactional
public class ClientCommsService {
    private final JdbcTemplate jdbc;
    private final UserAdminService userAdmin;
    private final MatterAccessService matters;
    private final NotificationService notifications;
    private final AuditService audit;

    public ClientCommsService(JdbcTemplate jdbc, UserAdminService userAdmin, MatterAccessService matters,
                              NotificationService notifications, AuditService audit) {
        this.jdbc = jdbc;
        this.userAdmin = userAdmin;
        this.matters = matters;
        this.notifications = notifications;
        this.audit = audit;
    }

    // ---- portal accounts ---------------------------------------------------------------------------------

    public PortalUser invite(UUID clientId, InviteRequest req) {
        requireClient(clientId);
        var user = userAdmin.create(new CreateUserRequest(req.email(), req.fullName(), null, List.of("CLIENT")));
        jdbc.update("insert into client_users (user_id, client_id, created_by) values (?, ?, ?)",
                user.id(), clientId, CurrentUser.require().id());
        audit.record("PORTAL_ACCESS_GRANTED", "CLIENT", clientId.toString(), Map.of("userId", user.id().toString()));
        return new PortalUser(user.id(), user.email(), user.fullName(), user.status());
    }

    @Transactional(readOnly = true)
    public List<PortalUser> portalUsers(UUID clientId) {
        requireClient(clientId);
        return jdbc.query("""
                select u.id, u.email, u.full_name, u.status from client_users c join users u on u.id = c.user_id
                where c.client_id = ? order by u.full_name
                """, (rs, i) -> new PortalUser(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4)),
                clientId);
    }

    /** Sends the invitation again to a portal user who has not activated the account yet. */
    public void resendInvite(UUID clientId, UUID userId) {
        requireClient(clientId);
        Boolean linked = jdbc.queryForObject("select exists (select 1 from client_users where user_id = ? and client_id = ?)",
                Boolean.class, userId, clientId);
        if (!Boolean.TRUE.equals(linked)) throw ApiException.notFound("Portal user");
        userAdmin.resendInvite(userId);
        audit.record("PORTAL_INVITE_RESENT", "CLIENT", clientId.toString(), Map.of("userId", userId.toString()));
    }

    public void revoke(UUID clientId, UUID userId) {
        requireClient(clientId);
        Boolean linked = jdbc.queryForObject("select exists (select 1 from client_users where user_id = ? and client_id = ?)",
                Boolean.class, userId, clientId);
        if (!Boolean.TRUE.equals(linked)) throw ApiException.notFound("Portal user");
        userAdmin.setStatus(userId, StatusChange.DISABLED);
        audit.record("PORTAL_ACCESS_REVOKED", "CLIENT", clientId.toString(), Map.of("userId", userId.toString()));
    }

    // ---- messages ---------------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<Message> messages(UUID clientId) {
        requireClient(clientId);
        return jdbc.query("""
                select m.id, m.matter_id, x.reference, m.sender_kind, u.full_name, m.body, m.created_at, m.read_at is not null
                from messages m join users u on u.id = m.sender_user_id left join matters x on x.id = m.matter_id
                where m.client_id = ? order by m.created_at
                """, (rs, i) -> new Message(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3),
                rs.getString(4), rs.getString(5), rs.getString(6), rs.getTimestamp(7).toInstant(), rs.getBoolean(8)), clientId)
                .stream().filter(m -> m.matterId() == null || matters.canRead(m.matterId())).toList();
    }

    public Message send(UUID clientId, MessageRequest req) {
        requireClient(clientId);
        if (req.matterId() != null) requireClientMatter(clientId, req.matterId());
        UUID id = jdbc.queryForObject("""
                insert into messages (client_id, matter_id, sender_user_id, sender_kind, body)
                values (?, ?, ?, 'STAFF', ?) returning id
                """, UUID.class, clientId, req.matterId(), CurrentUser.require().id(), req.body().trim());
        jdbc.query("select user_id from client_users where client_id = ?", rs -> {
            notifications.create(rs.getObject(1, UUID.class), "PORTAL_MESSAGE", "You have a new message from your law firm", "/portal/messages");
        }, clientId);
        audit.record("CLIENT_MESSAGE_SENT", "CLIENT", clientId.toString(), null);
        return messages(clientId).stream().filter(m -> m.id().equals(id)).findFirst().orElseThrow();
    }

    /** Marks the client's messages as seen by staff (only those the staff member may see). */
    public void markRead(UUID clientId) {
        messages(clientId).stream().filter(m -> "CLIENT".equals(m.senderKind()) && !m.read()).forEach(m ->
                jdbc.update("update messages set read_at = now() where id = ?", m.id()));
    }

    // ---- communication log ------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<Communication> communications(UUID clientId) {
        requireClient(clientId);
        return jdbc.query("""
                select c.id, c.matter_id, m.reference, c.channel, c.direction, c.summary, c.occurred_at, u.full_name
                from communication_log c join users u on u.id = c.logged_by left join matters m on m.id = c.matter_id
                where c.client_id = ? order by c.occurred_at desc limit 200
                """, (rs, i) -> new Communication(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3),
                rs.getString(4), rs.getString(5), rs.getString(6), rs.getTimestamp(7).toInstant(), rs.getString(8)), clientId)
                .stream().filter(c -> c.matterId() == null || matters.canRead(c.matterId())).toList();
    }

    public Communication log(UUID clientId, CommunicationRequest req) {
        requireClient(clientId);
        String channel = req.channel().toUpperCase();
        String direction = req.direction().toUpperCase();
        if (!List.of("CALL", "MEETING", "EMAIL", "LETTER", "SMS", "OTHER").contains(channel)
                || !List.of("INBOUND", "OUTBOUND").contains(direction)) {
            throw ApiException.badRequest("INVALID_CHANNEL", "Unknown channel or direction");
        }
        if (req.matterId() != null) requireClientMatter(clientId, req.matterId());
        UUID id = jdbc.queryForObject("""
                insert into communication_log (client_id, matter_id, channel, direction, summary, occurred_at, logged_by)
                values (?, ?, ?, ?, ?, ?, ?) returning id
                """, UUID.class, clientId, req.matterId(), channel, direction, req.summary().trim(),
                Timestamp.from(req.occurredAt() == null ? Instant.now() : req.occurredAt()), CurrentUser.require().id());
        audit.record("COMMUNICATION_LOGGED", "CLIENT", clientId.toString(), Map.of("channel", channel));
        return communications(clientId).stream().filter(c -> c.id().equals(id)).findFirst().orElseThrow();
    }

    // ---- helpers ----------------------------------------------------------------------------------------

    private void requireClient(UUID clientId) {
        if (Boolean.FALSE.equals(jdbc.queryForObject("select exists (select 1 from clients where id = ?)", Boolean.class, clientId))) {
            throw ApiException.notFound("Client");
        }
    }

    private void requireClientMatter(UUID clientId, UUID matterId) {
        Boolean ok = jdbc.queryForObject("select exists (select 1 from matters where id = ? and client_id = ?)",
                Boolean.class, matterId, clientId);
        if (!Boolean.TRUE.equals(ok) || !matters.canRead(matterId)) throw ApiException.notFound("Matter");
    }
}
