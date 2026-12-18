package rw.lexora.portal;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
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
    private final MessageAttachmentService attachments;

    public ClientCommsService(JdbcTemplate jdbc, UserAdminService userAdmin, MatterAccessService matters,
                              NotificationService notifications, AuditService audit,
                              MessageAttachmentService attachments) {
        this.attachments = attachments;
        this.jdbc = jdbc;
        this.userAdmin = userAdmin;
        this.matters = matters;
        this.notifications = notifications;
        this.audit = audit;
    }

    // ---- portal accounts ---------------------------------------------------------------------------------

    public PortalUser invite(UUID clientId, InviteRequest req) {
        requireClient(clientId);
        explainTakenEmail(clientId, req.email());
        var user = userAdmin.create(new CreateUserRequest(req.email(), req.fullName(), null, List.of("CLIENT")));
        jdbc.update("insert into client_users (user_id, client_id, created_by) values (?, ?, ?)",
                user.id(), clientId, CurrentUser.require().id());
        audit.record("PORTAL_ACCESS_GRANTED", "CLIENT", clientId.toString(), Map.of("userId", user.id().toString()));
        return new PortalUser(user.id(), user.email(), user.fullName(), user.status());
    }

    private record Holder(UUID clientId, String clientReference, boolean portal) {}

    /** An email can belong to one account only. Say who holds it, so staff know what to do instead of just "already exists". */
    private void explainTakenEmail(UUID clientId, String email) {
        List<Holder> holders = jdbc.query("""
                select cu.client_id, c.reference,
                       exists (select 1 from user_roles ur join roles r on r.id = ur.role_id
                               where ur.user_id = u.id and r.code = 'CLIENT') as portal
                from users u left join client_users cu on cu.user_id = u.id left join clients c on c.id = cu.client_id
                where lower(u.email) = lower(?)
                """, (rs, i) -> new Holder(rs.getObject(1, UUID.class), rs.getString(2), rs.getBoolean(3)), email.trim());
        if (holders.isEmpty()) return;
        Holder h = holders.get(0);
        if (!h.portal()) {
            throw ApiException.conflict("This email already belongs to a staff account, so it cannot also be a client's portal login. Use a different email.");
        }
        if (clientId.equals(h.clientId())) {
            throw ApiException.conflict("This person already has portal access for this client.");
        }
        throw ApiException.conflict("This email already has portal access for another client" + (h.clientReference() == null ? "" : " (" + h.clientReference() + ")")
                + ". A portal login belongs to one client: use a different email, or remove that login from its client first if it was never activated.");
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

    /**
     * Permanently removes a portal login that was never activated (invited by mistake or for testing), which frees
     * its email address. Once someone has used the account it is kept for the record: revoke it instead.
     */
    public void remove(UUID clientId, UUID userId) {
        requireClient(clientId);
        Boolean linked = jdbc.queryForObject("select exists (select 1 from client_users where user_id = ? and client_id = ?)",
                Boolean.class, userId, clientId);
        if (!Boolean.TRUE.equals(linked)) throw ApiException.notFound("Portal user");
        var account = jdbc.queryForMap("select status, email from users where id = ?", userId);
        if (!"PENDING".equals(account.get("status"))) {
            throw new ApiException(HttpStatus.CONFLICT, "PORTAL_USER_ACTIVE",
                    "This person has already used the account, so it cannot be removed. Revoke access instead.");
        }
        try {
            jdbc.update("delete from client_users where user_id = ?", userId);
            jdbc.update("delete from refresh_tokens where user_id = ?", userId);
            jdbc.update("delete from users where id = ?", userId); // role links and invitation links go with it
        } catch (DataIntegrityViolationException e) {
            throw new ApiException(HttpStatus.CONFLICT, "PORTAL_USER_HAS_HISTORY",
                    "This account appears in existing records and cannot be removed. Revoke access instead.");
        }
        audit.record("PORTAL_ACCESS_REMOVED", "CLIENT", clientId.toString(), Map.of("email", String.valueOf(account.get("email"))));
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
        List<Message> visible = jdbc.query("""
                select m.id, m.matter_id, x.reference, m.sender_kind, u.full_name, m.body, m.created_at, m.read_at
                from messages m join users u on u.id = m.sender_user_id left join matters x on x.id = m.matter_id
                where m.client_id = ? order by m.created_at
                """, (rs, i) -> new Message(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3),
                rs.getString(4), rs.getString(5), rs.getString(6), rs.getTimestamp(7).toInstant(),
                rs.getTimestamp(8) == null ? null : rs.getTimestamp(8).toInstant()), clientId)
                .stream().filter(m -> m.matterId() == null || matters.canRead(m.matterId())).toList();
        return attachments.enrich(visible);
    }

    public rw.lexora.portal.PortalDtos.Attachment attach(UUID clientId, UUID messageId, org.springframework.web.multipart.MultipartFile file) {
        requireClient(clientId);
        Message m = messages(clientId).stream().filter(x -> x.id().equals(messageId)).findFirst().orElseThrow(() -> ApiException.notFound("Message"));
        if (m.matterId() != null) matters.requireWritable(m.matterId());
        return attachments.attach(clientId, messageId, "STAFF", file);
    }

    public rw.lexora.documents.DocumentService.FileContent attachment(UUID clientId, UUID attachmentId) {
        requireClient(clientId);
        return attachments.open(clientId, attachmentId, matters::canRead);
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

    /**
     * Removes one message for good. The text is gone, but the audit trail keeps who deleted it, when, why, who wrote it
     * and when it was sent (never the text itself).
     */
    @Transactional
    public void deleteMessage(UUID clientId, UUID messageId, String reason) {
        Message m = messages(clientId).stream().filter(x -> x.id().equals(messageId)).findFirst()
                .orElseThrow(() -> ApiException.notFound("Message"));
        UUID sender = jdbc.queryForObject("select sender_user_id from messages where id = ?", UUID.class, messageId);
        List<String> files = attachments.keysOf(messageId);
        jdbc.update("delete from messages where id = ? and client_id = ?", messageId, clientId);
        attachments.removeFiles(files);
        Map<String, Object> details = new java.util.LinkedHashMap<>();
        details.put("messageId", messageId.toString());
        details.put("senderKind", m.senderKind());
        details.put("senderUserId", String.valueOf(sender));
        details.put("sentAt", m.createdAt().toString());
        if (m.matterId() != null) details.put("matterId", m.matterId().toString());
        details.put("reason", reason.trim());
        audit.record("CLIENT_MESSAGE_DELETED", "CLIENT", clientId.toString(), details);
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
