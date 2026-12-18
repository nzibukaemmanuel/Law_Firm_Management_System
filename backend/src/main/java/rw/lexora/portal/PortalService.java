package rw.lexora.portal;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import rw.lexora.audit.AuditService;
import rw.lexora.common.api.ApiException;
import rw.lexora.documents.DocumentService.FileContent;
import rw.lexora.documents.DocumentStorage;
import rw.lexora.identity.security.CurrentUser;
import rw.lexora.notification.NotificationService;
import rw.lexora.portal.PortalDtos.*;

/**
 * What a signed-in client may see. The client is resolved from the signed-in user (client_users), never from
 * a request parameter, so one client cannot ask for another's data. Clients never see: privileged notes, internal
 * timeline, other parties' details, drafts, internal documents, HIGHLY_CONFIDENTIAL documents, or staff names beyond
 * the lead lawyer. Every document download is written to the document access log.
 */
@Service
@Transactional
public class PortalService {
    private final JdbcTemplate jdbc;
    private final DocumentStorage storage;
    private final MessageAttachmentService attachments;
    private final NotificationService notifications;
    private final AuditService audit;
    private final ClientUpdateService updates;

    public PortalService(JdbcTemplate jdbc, DocumentStorage storage, NotificationService notifications, AuditService audit,
                         ClientUpdateService updates, MessageAttachmentService attachments) {
        this.updates = updates;
        this.attachments = attachments;
        this.jdbc = jdbc;
        this.storage = storage;
        this.notifications = notifications;
        this.audit = audit;
    }

    public UUID currentClientId() { return clientId(); }

    private UUID clientId() {
        return jdbc.query("select client_id from client_users where user_id = ?", (rs, i) -> rs.getObject(1, UUID.class),
                CurrentUser.require().id()).stream().findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.FORBIDDEN, "NOT_A_PORTAL_USER", "No client account is linked to this login"));
    }

    @Transactional(readOnly = true)
    public Me me() {
        return jdbc.queryForObject("""
                select coalesce(c.company_name, trim(coalesce(c.first_name,'') || ' ' || coalesce(c.last_name,''))), c.reference
                from clients c where c.id = ?
                """, (rs, i) -> new Me(rs.getString(1), rs.getString(2), CurrentUser.require().fullName()), clientId());
    }

    /**
     * What the firm holds for this client, newest first, with the balance after each line. Only system wording is shown:
     * the description staff type on an entry can hold internal remarks, so it is not sent to the client.
     */
    @Transactional(readOnly = true)
    public Funds funds() {
        UUID c = clientId();
        record Raw(LocalDate date, String kind, long amount, String method, String reference, String invoice) {}
        List<Raw> rows = jdbc.query("""
                select e.entry_date, e.kind, e.signed_amount, e.method, e.reference, i.invoice_number
                from trust_entries e left join invoices i on i.id = e.invoice_id
                where e.client_id = ? order by e.entry_date, e.created_at, e.id
                """, (rs, n) -> new Raw(rs.getDate(1).toLocalDate(), rs.getString(2), rs.getLong(3), rs.getString(4),
                rs.getString(5), rs.getString(6)), c);
        long running = 0;
        List<FundsEntry> out = new java.util.ArrayList<>();
        for (Raw r : rows) {
            running += r.amount();
            String label = switch (r.kind()) {
                case "DEPOSIT" -> "Money received from you";
                case "WITHDRAWAL" -> "Money paid out";
                case "INVOICE_TRANSFER" -> "Paid towards invoice " + r.invoice();
                default -> "Correction";
            };
            out.add(new FundsEntry(r.date(), label, r.amount(), running, r.reference()));
        }
        java.util.Collections.reverse(out);
        Long held = jdbc.query("select balance from trust_accounts where client_id = ?", rs -> rs.next() ? rs.getLong(1) : 0L, c);
        return new Funds(held == null ? 0 : held, out);
    }

    @Transactional(readOnly = true)
    public Home home() {
        UUID c = clientId();
        NextAppointment next = jdbc.query("""
                select a.topic, a.preferred_start, a.duration_minutes, e.location, a.event_id from appointment_requests a
                left join calendar_events e on e.id = a.event_id
                where a.client_id = ? and a.status = 'CONFIRMED' and a.preferred_start >= now()
                  and (e.id is null or e.status = 'SCHEDULED')
                order by a.preferred_start limit 1
                """, rs -> rs.next() ? new NextAppointment(rs.getString(1), rs.getTimestamp(2).toInstant(), rs.getInt(3),
                rs.getString(4), rs.getObject(5, UUID.class)) : null, c);
        return new Home(next,
                count("select count(*) from messages where client_id = ? and sender_kind = 'STAFF' and read_at is null", c),
                count("select count(*) from invoices where client_id = ? and status in ('ISSUED','PARTIALLY_PAID') and balance > 0", c),
                count("select count(*) from invoices where client_id = ? and status in ('ISSUED','PARTIALLY_PAID') and balance > 0 and due_date < current_date", c),
                jdbc.queryForObject("select coalesce(sum(balance), 0) from invoices where client_id = ? and status in ('ISSUED','PARTIALLY_PAID')", Long.class, c),
                jdbc.queryForObject("""
                        select count(*) from documents d where d.shared_with_client and d.status = 'ACTIVE'
                          and d.confidentiality <> 'HIGHLY_CONFIDENTIAL' and d.updated_at > now() - interval '14 days'
                          and (d.client_id = ? or d.matter_id in (select id from matters where client_id = ?))
                        """, Integer.class, c, c),
                count("select count(*) from portal_uploads where client_id = ? and status = 'PENDING'", c),
                count("select count(*) from appointment_requests where client_id = ? and status = 'PENDING'", c),
                count("select count(*) from matters where client_id = ? and status not in ('CLOSED','ARCHIVED')", c),
                jdbc.queryForObject("select coalesce(sum(paid_amount - refunded_amount), 0) from invoices where client_id = ? and status in ('ISSUED','PARTIALLY_PAID','PAID','CREDITED')", Long.class, c),
                jdbc.query("""
                        select p.amount, p.paid_on, i.invoice_number from payments p join invoices i on i.id = p.invoice_id
                        where i.client_id = ? and i.status <> 'VOID' and i.invoice_number is not null and not exists (select 1 from payment_reversals rv where rv.payment_id = p.id)
                        order by p.paid_on desc, p.recorded_at desc limit 1
                        """, rs -> rs.next() ? new LastPayment(rs.getLong(1), rs.getDate(2).toLocalDate(), rs.getString(3)) : null, c),
                count("select count(*) from payment_claims where client_id = ? and status = 'WAITING'", c),
                jdbc.queryForObject("select coalesce(sum(amount), 0) from payment_claims where client_id = ? and status = 'WAITING'", Long.class, c));
    }

    private int count(String sql, UUID clientId) {
        Integer n = jdbc.queryForObject(sql, Integer.class, clientId);
        return n == null ? 0 : n;
    }

    @Transactional(readOnly = true)
    public List<PortalMatter> matters() {
        return jdbc.query("""
                select m.id, m.reference, m.title, m.status, cat.name, m.opened_on,
                       (select u.full_name from matter_assignments a join users u on u.id = a.user_id
                        where a.matter_id = m.id and a.role = 'LEAD' limit 1),
                       m.client_next_step, m.client_next_step_on,
                       (select e.id from calendar_events e where e.matter_id = m.id and e.event_type = 'HEARING' and e.status = 'SCHEDULED'
                          and e.starts_at > now() order by e.starts_at limit 1)
                from matters m left join matter_categories cat on cat.id = m.category_id
                where m.client_id = ? order by m.opened_on desc
                """, (rs, i) -> new PortalMatter(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4),
                rs.getString(5), rs.getDate(6).toLocalDate(), rs.getString(7), rs.getString(8),
                rs.getDate(9) == null ? null : rs.getDate(9).toLocalDate(), hearing(rs.getObject(10, UUID.class))), clientId());
    }

    private NextHearing hearing(UUID id) {
        if (id == null) return null;
        return jdbc.queryForObject("select starts_at, court from calendar_events where id = ?",
                (rs, i) -> new NextHearing(id, rs.getTimestamp(1).toInstant(), rs.getString(2)), id);
    }


    /** What the firm has told the client about one of their own matters. Someone else's matter is "not found". */
    @Transactional(readOnly = true)
    public List<ClientUpdateService.ProgressItem> progress(UUID matterId) {
        if (!Boolean.TRUE.equals(jdbc.queryForObject("select exists (select 1 from matters where id = ? and client_id = ?)",
                Boolean.class, matterId, clientId()))) {
            throw ApiException.notFound("Matter");
        }
        List<ClientUpdateService.ProgressItem> items = new java.util.ArrayList<>(updates.progressFor(matterId));
        // Coming hearings: only that there is one, where and when. The event's own title and notes stay internal.
        jdbc.query("""
                select id, starts_at, court from calendar_events
                where matter_id = ? and event_type = 'HEARING' and status = 'SCHEDULED' and starts_at > now() order by starts_at
                """, (org.springframework.jdbc.core.RowCallbackHandler) rs -> {
            String court = rs.getString(3);
            items.add(new ClientUpdateService.ProgressItem("HEARING", court == null ? "Court hearing" : "Court hearing at " + court, null,
                    rs.getTimestamp(2).toInstant(), rs.getObject(1, UUID.class)));
        }, matterId);
        items.sort(java.util.Comparator.comparing(ClientUpdateService.ProgressItem::at).reversed());
        return items;
    }

    @Transactional(readOnly = true)
    public List<PortalDocument> documents() {
        UUID c = clientId();
        return jdbc.query("""
                select d.id, d.title, cat.name, m.reference, d.current_version_no, d.updated_at from documents d
                left join document_categories cat on cat.id = d.category_id left join matters m on m.id = d.matter_id
                where d.shared_with_client and d.status = 'ACTIVE' and d.confidentiality <> 'HIGHLY_CONFIDENTIAL'
                  and (d.client_id = ? or d.matter_id in (select id from matters where client_id = ?))
                order by d.updated_at desc
                """, (rs, i) -> new PortalDocument(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4),
                rs.getInt(5), rs.getTimestamp(6).toInstant()), c, c);
    }

    public FileContent download(UUID id) {
        UUID c = clientId();
        var row = jdbc.query("""
                select v.storage_key, v.original_filename, v.content_type, v.size_bytes, d.current_version_no
                from documents d join document_versions v on v.document_id = d.id and v.version_no = d.current_version_no
                where d.id = ? and d.shared_with_client and d.status = 'ACTIVE' and d.confidentiality <> 'HIGHLY_CONFIDENTIAL'
                  and v.scan_status <> 'QUARANTINED'
                  and (d.client_id = ? or d.matter_id in (select id from matters where client_id = ?))
                """, rs -> rs.next() ? new Object[] {rs.getString(1), rs.getString(2), rs.getString(3), rs.getLong(4), rs.getInt(5)} : null,
                id, c, c);
        if (row == null) throw ApiException.notFound("Document");
        String ip = RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes a
                ? ((HttpServletRequest) a.getRequest()).getRemoteAddr() : null;
        jdbc.update("insert into document_access_log (document_id, version_no, user_id, action, ip_address) values (?, ?, ?, 'DOWNLOAD', ?)",
                id, row[4], CurrentUser.require().id(), ip);
        audit.record("PORTAL_DOCUMENT_DOWNLOADED", "DOCUMENT", id.toString(), null);
        try {
            return new FileContent((String) row[1], (String) row[2], (long) row[3], storage.open((String) row[0]));
        } catch (IOException e) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "STORAGE_ERROR", "The file is currently unavailable");
        }
    }

    @Transactional(readOnly = true)
    public List<PortalInvoice> invoices() {
        return jdbc.query("""
                select i.id, i.invoice_number, coalesce(m.reference, '-'), i.status, i.total, i.paid_amount, i.issued_on, i.due_date, i.balance, i.credited_amount, i.withheld_amount, i.refunded_amount from invoices i
                left join matters m on m.id = i.matter_id where i.client_id = ? and i.status in ('ISSUED','PARTIALLY_PAID','PAID','CREDITED')
                order by i.issued_on desc, i.created_at desc
                """, (rs, n) -> {
            UUID id = rs.getObject(1, UUID.class);
            List<Line> lines = jdbc.query("select description, amount from invoice_items where invoice_id = ? order by line_no",
                    (r, k) -> new Line(r.getString(1), r.getLong(2)), id);
            long total = rs.getLong(5);
            long paid = rs.getLong(6);
            LocalDate due = rs.getDate(8) == null ? null : rs.getDate(8).toLocalDate();
            List<PortalPayment> payments = jdbc.query("select p.paid_on, p.amount, p.method, p.id, p.receipt_number from payments p where p.invoice_id = ? and not exists (select 1 from payment_reversals rv where rv.payment_id = p.id) order by p.paid_on desc, p.recorded_at desc",
                    (r, k) -> new PortalPayment(r.getObject(4, UUID.class), r.getDate(1).toLocalDate(), r.getLong(2), r.getString(3), r.getString(5)), id);
            long subtotal = lines.stream().mapToLong(Line::amount).sum();
            return new PortalInvoice(id, rs.getString(2), rs.getString(3), rs.getString(4), total, paid, rs.getLong(9),
                    rs.getDate(7).toLocalDate(), due, lines, payments, Math.max(0, total - subtotal), rs.getLong(10),
                    rs.getLong(11), rs.getLong(12));
        }, clientId());
    }

    @Transactional(readOnly = true)
    public List<Message> messages() {
        return attachments.enrich(jdbc.query("""
                select m.id, m.matter_id, x.reference, m.sender_kind, u.full_name, m.body, m.created_at, m.read_at
                from messages m join users u on u.id = m.sender_user_id left join matters x on x.id = m.matter_id
                where m.client_id = ? order by m.created_at
                """, (rs, i) -> new Message(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3),
                rs.getString(4), "STAFF".equals(rs.getString(4)) ? rs.getString(5) : "You", rs.getString(6),
                rs.getTimestamp(7).toInstant(), rs.getTimestamp(8) == null ? null : rs.getTimestamp(8).toInstant()), clientId()));
    }

    public rw.lexora.portal.PortalDtos.Attachment attach(UUID messageId, org.springframework.web.multipart.MultipartFile file) {
        return attachments.attach(clientId(), messageId, "CLIENT", file);
    }

    public FileContent attachment(UUID attachmentId) {
        return attachments.open(clientId(), attachmentId, m -> true);
    }

    /** Marks staff messages as read by the client. */
    public void markRead() {
        jdbc.update("update messages set read_at = now() where client_id = ? and sender_kind = 'STAFF' and read_at is null", clientId());
    }

    public Message send(MessageRequest req) {
        UUID c = clientId();
        if (req.matterId() != null && !Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists (select 1 from matters where id = ? and client_id = ?)", Boolean.class, req.matterId(), c))) {
            throw ApiException.notFound("Matter");
        }
        UUID id = jdbc.queryForObject("""
                insert into messages (client_id, matter_id, sender_user_id, sender_kind, body)
                values (?, ?, ?, 'CLIENT', ?) returning id
                """, UUID.class, c, req.matterId(), CurrentUser.require().id(), req.body().trim());
        // tell the matter's lawyers, or whoever last wrote to this client
        List<UUID> staff = req.matterId() != null
                ? jdbc.query("select user_id from matter_assignments where matter_id = ?", (rs, i) -> rs.getObject(1, UUID.class), req.matterId())
                : jdbc.query("select distinct sender_user_id from messages where client_id = ? and sender_kind = 'STAFF'",
                (rs, i) -> rs.getObject(1, UUID.class), c);
        staff.forEach(u -> notifications.create(u, "CLIENT_MESSAGE", "A client sent you a message", "/clients/" + c));
        audit.record("PORTAL_MESSAGE_SENT", "CLIENT", c.toString(), null);
        return messages().stream().filter(m -> m.id().equals(id)).findFirst().orElseThrow();
    }
}
