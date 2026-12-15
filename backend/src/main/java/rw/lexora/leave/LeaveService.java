package rw.lexora.leave;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.audit.AuditService;
import rw.lexora.common.api.ApiException;
import rw.lexora.identity.security.CurrentUser;
import rw.lexora.notification.NotificationService;

/**
 * Staff leave: requests, balances and approval. Days are working days (Monday to Friday) less public holidays. A request stays inside one calendar year. Nobody approves their own request.
 */
@Service
@Transactional
public class LeaveService {
    public record LeaveType(String code, String name, Integer annualDays, boolean paid, boolean active) {}
    public record Balance(String code, String name, Integer entitlement, int used, int pending, Integer remaining) {}
    public record LeaveRequest(UUID id, UUID userId, String userName, String type, String typeName, LocalDate startDate,
                               LocalDate endDate, int days, String reason, String status, String decisionNote,
                               String decidedByName, Instant decidedAt, Instant createdAt) {}

    public record CreateRequest(@NotBlank String type, @NotNull LocalDate startDate, @NotNull LocalDate endDate,
                                @Size(max = 500) String reason) {}
    public record Holiday(LocalDate date, String name) {}
    public record HolidayRequest(@NotNull LocalDate date, @NotBlank @Size(max = 100) String name) {}
    public record Decision(@Size(max = 500) String note) {}
    public record TypeUpdate(@PositiveOrZero Integer annualDays, boolean active) {}

    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final NotificationService notifications;

    public LeaveService(JdbcTemplate jdbc, AuditService audit, NotificationService notifications) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.notifications = notifications;
    }

    public static int workingDays(LocalDate from, LocalDate to) {
        return workingDays(from, to, Set.of());
    }

    /** Monday to Friday, not counting the given public holidays. */
    public static int workingDays(LocalDate from, LocalDate to, Set<LocalDate> holidays) {
        int n = 0;
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            if (d.getDayOfWeek() != DayOfWeek.SATURDAY && d.getDayOfWeek() != DayOfWeek.SUNDAY && !holidays.contains(d)) n++;
        }
        return n;
    }

    @Transactional(readOnly = true)
    public List<Holiday> holidays(int year) {
        return jdbc.query("select holiday_date, name from public_holidays where extract(year from holiday_date) = ? order by holiday_date",
                (rs, i) -> new Holiday(rs.getDate(1).toLocalDate(), rs.getString(2)), year);
    }

    public Holiday addHoliday(HolidayRequest req) {
        String name = req.name().trim();
        int n = jdbc.update("insert into public_holidays (holiday_date, name) values (?, ?) on conflict do nothing", req.date(), name);
        if (n == 0) throw new ApiException(HttpStatus.CONFLICT, "HOLIDAY_EXISTS", "That date is already a public holiday");
        audit.record("PUBLIC_HOLIDAY_ADDED", "PUBLIC_HOLIDAY", req.date().toString(), Map.of("name", name));
        return new Holiday(req.date(), name);
    }

    public void removeHoliday(LocalDate date) {
        if (jdbc.update("delete from public_holidays where holiday_date = ?", date) == 0) throw ApiException.notFound("Public holiday");
        audit.record("PUBLIC_HOLIDAY_REMOVED", "PUBLIC_HOLIDAY", date.toString(), null);
    }

    private Set<LocalDate> holidaysBetween(LocalDate from, LocalDate to) {
        return new HashSet<>(jdbc.query("select holiday_date from public_holidays where holiday_date between ? and ?",
                (rs, i) -> rs.getDate(1).toLocalDate(), from, to));
    }

    @Transactional(readOnly = true)
    public List<LeaveType> types() {
        return jdbc.query("select code, name, annual_days, paid, active from leave_types order by sort_order",
                (rs, i) -> new LeaveType(rs.getString(1), rs.getString(2), (Integer) rs.getObject(3), rs.getBoolean(4), rs.getBoolean(5)));
    }

    public LeaveType updateType(String code, TypeUpdate req) {
        int n = jdbc.update("update leave_types set annual_days = ?, active = ? where code = ?", req.annualDays(), req.active(), code);
        if (n == 0) throw ApiException.notFound("Leave type");
        audit.record("LEAVE_TYPE_CHANGED", "LEAVE_TYPE", code,
                Map.of("annualDays", String.valueOf(req.annualDays()), "active", req.active()));
        return types().stream().filter(t -> t.code().equals(code)).findFirst().orElseThrow();
    }

    @Transactional(readOnly = true)
    public List<Balance> balance(int year) {
        UUID me = CurrentUser.require().id();
        return jdbc.query("""
                select t.code, t.name, t.annual_days,
                  coalesce(sum(r.days) filter (where r.status = 'APPROVED'), 0),
                  coalesce(sum(r.days) filter (where r.status = 'PENDING'), 0)
                from leave_types t
                left join leave_requests r on r.leave_type = t.code and r.user_id = ? and extract(year from r.start_date) = ?
                where t.active
                group by t.code, t.name, t.annual_days, t.sort_order order by t.sort_order
                """, (rs, i) -> {
            Integer ent = (Integer) rs.getObject(3);
            int used = rs.getInt(4), pending = rs.getInt(5);
            return new Balance(rs.getString(1), rs.getString(2), ent, used, pending, ent == null ? null : ent - used - pending);
        }, me, year);
    }

    public LeaveRequest create(CreateRequest req) {
        UUID me = CurrentUser.require().id();
        LeaveType type = types().stream().filter(t -> t.code().equals(req.type()) && t.active()).findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "INVALID_LEAVE_TYPE", "Choose a valid leave type"));
        if (req.endDate().isBefore(req.startDate())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_DATES", "The end date is before the start date");
        }
        if (req.startDate().getYear() != req.endDate().getYear()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SPANS_YEARS", "Leave across two years must be requested as two requests");
        }
        int days = workingDays(req.startDate(), req.endDate(), holidaysBetween(req.startDate(), req.endDate()));
        if (days == 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "NO_WORKING_DAYS", "The selected dates are all weekends or public holidays");
        }
        Integer clash = jdbc.queryForObject("""
                select count(*) from leave_requests where user_id = ? and status in ('PENDING','APPROVED')
                  and start_date <= ? and end_date >= ?""", Integer.class, me, req.endDate(), req.startDate());
        if (clash != null && clash > 0) {
            throw new ApiException(HttpStatus.CONFLICT, "LEAVE_OVERLAP", "You already have leave requested for part of these dates");
        }
        requireBalance(me, type, req.startDate().getYear(), days);
        UUID id = jdbc.queryForObject("""
                insert into leave_requests (user_id, leave_type, start_date, end_date, days, reason)
                values (?, ?, ?, ?, ?, ?) returning id""", UUID.class, me, type.code(), req.startDate(), req.endDate(), days,
                req.reason() == null || req.reason().isBlank() ? null : req.reason().trim());
        audit.record("LEAVE_REQUESTED", "LEAVE", id.toString(), Map.of("type", type.code(), "days", days));
        UUID requester = me;
        jdbc.query("""
                select distinct u.id from users u join user_roles ur on ur.user_id = u.id
                join role_permissions rp on rp.role_id = ur.role_id join permissions p on p.id = rp.permission_id
                where p.code = 'LEAVE_APPROVE' and u.status = 'ACTIVE' and u.id <> ?""",
                (rs, i) -> rs.getObject(1, UUID.class), requester)
                .forEach(a -> notifications.notifyUser(a, "LEAVE", "A leave request is waiting for approval", "/leave"));
        return get(id);
    }

    private void requireBalance(UUID userId, LeaveType type, int year, int days) {
        if (type.annualDays() == null) return;
        Integer taken = jdbc.queryForObject("""
                select coalesce(sum(days), 0) from leave_requests where user_id = ? and leave_type = ?
                  and status in ('PENDING','APPROVED') and extract(year from start_date) = ?""",
                Integer.class, userId, type.code(), year);
        if (taken == null) taken = 0;
        if (taken + days > type.annualDays()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INSUFFICIENT_BALANCE",
                    "Only " + Math.max(0, type.annualDays() - taken) + " day(s) of " + type.name().toLowerCase() + " remain for " + year);
        }
    }

    @Transactional(readOnly = true)
    public List<LeaveRequest> mine() {
        return query("where r.user_id = ?", CurrentUser.require().id());
    }

    @Transactional(readOnly = true)
    public List<LeaveRequest> all(String status) {
        return status == null || status.isBlank() ? query("where true") : query("where r.status = ?", status.toUpperCase());
    }

    public LeaveRequest cancel(UUID id) {
        LeaveRequest r = get(id);
        if (!r.userId().equals(CurrentUser.require().id())) throw ApiException.notFound("Leave request");
        if (!r.status().equals("PENDING") && !(r.status().equals("APPROVED") && !r.startDate().isBefore(LocalDate.now()))) {
            throw new ApiException(HttpStatus.CONFLICT, "NOT_CANCELLABLE", "Only a pending request or approved leave that has not started can be cancelled");
        }
        jdbc.update("update leave_requests set status = 'CANCELLED' where id = ?", id);
        audit.record("LEAVE_CANCELLED", "LEAVE", id.toString(), null);
        return get(id);
    }

    public LeaveRequest decide(UUID id, boolean approve, String note) {
        LeaveRequest r = get(id);
        UUID me = CurrentUser.require().id();
        if (r.userId().equals(me)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "OWN_REQUEST", "You cannot decide your own leave request");
        }
        if (!r.status().equals("PENDING")) {
            throw new ApiException(HttpStatus.CONFLICT, "ALREADY_DECIDED", "This request has already been decided");
        }
        String n = note == null || note.isBlank() ? null : note.trim();
        if (!approve && n == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "NOTE_REQUIRED", "Give a reason when rejecting a request");
        }
        jdbc.update("update leave_requests set status = ?, decided_by = ?, decided_at = now(), decision_note = ? where id = ?",
                approve ? "APPROVED" : "REJECTED", me, n, id);
        audit.record(approve ? "LEAVE_APPROVED" : "LEAVE_REJECTED", "LEAVE", id.toString(), Map.of("userId", r.userId().toString()));
        notifications.notifyUser(r.userId(), "LEAVE", "Your leave request was " + (approve ? "approved" : "rejected"), "/leave");
        return get(id);
    }

    private LeaveRequest get(UUID id) {
        List<LeaveRequest> l = query("where r.id = ?", id);
        if (l.isEmpty()) throw ApiException.notFound("Leave request");
        return l.get(0);
    }

    private List<LeaveRequest> query(String where, Object... args) {
        return jdbc.query("""
                select r.id, r.user_id, u.full_name, r.leave_type, t.name, r.start_date, r.end_date, r.days, r.reason,
                       r.status, r.decision_note, d.full_name, r.decided_at, r.created_at
                from leave_requests r join users u on u.id = r.user_id join leave_types t on t.code = r.leave_type
                left join users d on d.id = r.decided_by
                """ + where + " order by r.start_date desc, r.created_at desc limit 500",
                (rs, i) -> new LeaveRequest(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3),
                        rs.getString(4), rs.getString(5), rs.getDate(6).toLocalDate(), rs.getDate(7).toLocalDate(),
                        rs.getInt(8), rs.getString(9), rs.getString(10), rs.getString(11), rs.getString(12),
                        rs.getTimestamp(13) == null ? null : rs.getTimestamp(13).toInstant(), rs.getTimestamp(14).toInstant()), args);
    }
}
