package rw.lexora.billing;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.audit.AuditService;
import rw.lexora.common.api.ApiException;
import rw.lexora.identity.security.CurrentUser;
import rw.lexora.matters.MatterService;
import rw.lexora.notification.NotificationService;

/**
 * End-of-day reconciliation of payments. The system works out what it says was received on a day for each payment
 * method; the cashier counts what they really hold and closes the day. A difference is recorded, never hidden, and
 * the managing partners are told. Payments are append-only and a closed day is never edited.
 */
@Service
@Transactional
public class DayEndService {
    static final List<String> METHODS = List.of("CASH", "BANK_TRANSFER", "MOBILE_MONEY", "CARD", "CHEQUE");

    public record Line(String method, long expected, int payments, long takenOut, Long counted, Long difference) {}

    public record Payment(UUID invoiceId, String invoiceNumber, String clientName, String method, String reference, long amount,
                          boolean reversed, String recordedBy) {}

    public record Closing(String closedBy, Instant closedAt, String notes) {}

    public record Day(LocalDate date, boolean closed, Closing closing, List<Line> lines, List<Payment> payments, long expectedTotal, Long countedTotal,
                      Long differenceTotal, boolean canClose) {}

    public record Count(@NotNull String method, @NotNull @PositiveOrZero Long counted) {}

    public record CloseRequest(@NotNull LocalDate date, @NotEmpty List<Count> counts, @Size(max = 1000) String notes) {}

    public record Recent(LocalDate date, long expected, long counted, long difference, String closedBy) {}

    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final NotificationService notifications;

    public DayEndService(JdbcTemplate jdbc, AuditService audit, NotificationService notifications) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.notifications = notifications;
    }

    @Transactional(readOnly = true)
    public Day day(LocalDate date) {
        var expected = new LinkedHashMap<String, long[]>(); // method -> {expected, count, takenOut}
        for (String m : METHODS) expected.put(m, new long[3]);
        var payments = new ArrayList<Payment>();
        jdbc.query("""
                select p.invoice_id, i.invoice_number, c.display_name, p.method, p.reference, p.amount, u.full_name,
                       exists (select 1 from payment_reversals r where r.payment_id = p.id) as reversed
                from payments p join invoices i on i.id = p.invoice_id join clients c on c.id = i.client_id
                     join users u on u.id = p.recorded_by
                where p.paid_on = ? order by p.recorded_at
                """, rs -> {
            boolean reversed = rs.getBoolean("reversed");
            long amount = rs.getLong("amount");
            long[] a = expected.get(rs.getString("method"));
            if (reversed) a[2] += amount; else { a[0] += amount; a[1]++; }
            payments.add(new Payment(rs.getObject("invoice_id", UUID.class), rs.getString("invoice_number"), rs.getString("display_name"),
                    rs.getString("method"), rs.getString("reference"), amount, reversed, rs.getString("full_name")));
        }, date);
        var counted = new LinkedHashMap<String, long[]>();
        var closing = new Closing[1];
        jdbc.query("""
                select d.method, d.counted, d.difference, d.notes, d.closed_at, u.full_name from daily_closes d join users u on u.id = d.closed_by
                where d.close_date = ?
                """, rs -> {
            counted.put(rs.getString("method"), new long[]{rs.getLong("counted"), rs.getLong("difference")});
            closing[0] = new Closing(rs.getString("full_name"), rs.getTimestamp("closed_at").toInstant(), rs.getString("notes"));
        }, date);
        boolean closed = !counted.isEmpty();
        var lines = new ArrayList<Line>();
        long exp = 0, cnt = 0, diff = 0;
        for (var e : expected.entrySet()) {
            long[] a = e.getValue();
            long[] c = counted.get(e.getKey());
            lines.add(new Line(e.getKey(), a[0], (int) a[1], a[2], c == null ? null : c[0], c == null ? null : c[1]));
            exp += a[0];
            if (c != null) { cnt += c[0]; diff += c[1]; }
        }
        boolean canClose = !closed && !date.isAfter(LocalDate.now(MatterService.FIRM_ZONE)) && CurrentUser.has("PAYMENT_RECORD");
        return new Day(date, closed, closing[0], lines, payments, exp, closed ? cnt : null, closed ? diff : null, canClose);
    }

    @Transactional(readOnly = true)
    public List<Recent> recent() {
        return jdbc.query("""
                select d.close_date, sum(d.expected) as expected, sum(d.counted) as counted, sum(d.difference) as difference, max(u.full_name) as closed_by
                from daily_closes d join users u on u.id = d.closed_by group by d.close_date order by d.close_date desc limit 30
                """, (rs, i) -> new Recent(rs.getObject(1, LocalDate.class), rs.getLong(2), rs.getLong(3), rs.getLong(4), rs.getString(5)));
    }

    public Day close(CloseRequest req) {
        if (req.date().isAfter(LocalDate.now(MatterService.FIRM_ZONE))) {
            throw ApiException.badRequest("FUTURE_DAY", "A day cannot be closed before it has happened");
        }
        Day before = day(req.date());
        if (before.closed()) throw ApiException.conflict("This day is already closed");
        var given = new LinkedHashMap<String, Long>();
        for (Count c : req.counts()) {
            String m = c.method().trim().toUpperCase();
            if (!METHODS.contains(m)) throw ApiException.badRequest("INVALID_METHOD", "Unknown payment method " + c.method());
            if (given.put(m, c.counted()) != null) throw ApiException.badRequest("DUPLICATE_METHOD", "Each payment method is counted once");
        }
        UUID me = CurrentUser.require().id();
        var rows = new ArrayList<Line>();
        long difference = 0, mismatches = 0;
        for (Line l : before.lines()) {
            // a method with nothing expected and nothing counted needs no row; anything else must be counted
            Long counted = given.get(l.method());
            if (counted == null) {
                if (l.expected() == 0) continue;
                throw ApiException.badRequest("COUNT_MISSING", "Count the money held for " + l.method().replace('_', ' ').toLowerCase());
            }
            long diff = counted - l.expected();
            difference += diff;
            if (diff != 0) mismatches++;
            rows.add(new Line(l.method(), l.expected(), l.payments(), l.takenOut(), counted, diff));
        }
        if (mismatches > 0 && blank(req.notes()) == null) {
            throw ApiException.badRequest("NOTE_REQUIRED", "The count does not match the records. Say what you think the reason is");
        }
        for (Line r : rows) {
            jdbc.update("insert into daily_closes (close_date, method, expected, counted, difference, notes, closed_by) values (?, ?, ?, ?, ?, ?, ?)",
                    req.date(), r.method(), r.expected(), r.counted(), r.difference(), blank(req.notes()), me);
        }
        audit.record("DAY_CLOSED", "PAYMENT_DAY", req.date().toString(), Map.of("difference", difference, "methodsDifferent", mismatches));
        if (mismatches > 0) {
            for (UUID partner : managingPartners()) {
                notifications.notifyUser(partner, "DAY_END_DIFFERENCE", "The count for " + req.date() + " is off by " + difference + " RWF", "/billing/day-end");
            }
        }
        return day(req.date());
    }

    private List<UUID> managingPartners() {
        return jdbc.query("""
                select distinct u.id from users u join user_roles ur on ur.user_id = u.id join roles r on r.id = ur.role_id
                where r.code = 'MANAGING_PARTNER' and u.status = 'ACTIVE'
                """, (rs, i) -> rs.getObject(1, UUID.class));
    }

    private static String blank(String s) { return s == null || s.isBlank() ? null : s.trim(); }
}
