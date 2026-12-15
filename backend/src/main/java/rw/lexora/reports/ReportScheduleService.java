package rw.lexora.reports;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.audit.AuditService;
import rw.lexora.common.api.ApiException;
import rw.lexora.documents.DocumentStorage;
import rw.lexora.identity.security.CurrentUser;
import rw.lexora.matters.MatterService;
import rw.lexora.reports.ReportService.Report;

/**
 * Reports produced on a schedule and kept in the app. Anyone who may see a report may schedule it and download its files;
 * nothing leaves the app, and every generation and download is audited. A run is claimed with an atomic update so two
 * servers never produce the same file twice.
 */
@Service
public class ReportScheduleService {
    private static final Logger log = LoggerFactory.getLogger(ReportScheduleService.class);
    static final LocalTime RUN_AT = LocalTime.of(6, 0);
    static final int KEEP = 12;
    private static final Map<String, String> AUTHORITY = Map.of("operations", "REPORT_OPERATIONS", "finance", "REPORT_FINANCE", "staff", "REPORT_STAFF");
    private static final Set<String> FORMATS = Set.of("xlsx", "pdf", "csv");

    public record Schedule(UUID id, String name, String kind, String format, String frequency, Integer dayOfWeek, Integer dayOfMonth,
                           boolean active, Instant nextRunAt, Instant lastRunAt, String lastError, String createdBy, boolean canManage) {}

    public record GeneratedFile(UUID id, UUID scheduleId, String scheduleName, String kind, String format, String filename, long sizeBytes, Instant generatedAt) {}

    public record ScheduleRequest(@NotBlank @Size(max = 100) String name, @NotBlank String kind, @NotBlank String format,
                                  @NotBlank String frequency, @Min(1) @Max(7) Integer dayOfWeek, @Min(1) @Max(28) Integer dayOfMonth) {}

    public record ActiveRequest(@NotNull Boolean active) {}

    public record Download(String filename, String contentType, InputStream content) {}

    private final JdbcTemplate jdbc;
    private final ReportService reports;
    private final DocumentStorage storage;
    private final AuditService audit;

    public ReportScheduleService(JdbcTemplate jdbc, ReportService reports, DocumentStorage storage, AuditService audit) {
        this.jdbc = jdbc;
        this.reports = reports;
        this.storage = storage;
        this.audit = audit;
    }

    // ---- when to run ------------------------------------------------------------------------------------------

    /** The first run time after {@code from}: 06:00 firm time on the chosen weekday (1 = Monday) or day of the month (1-28). */
    static Instant nextRun(String frequency, Integer dayOfWeek, Integer dayOfMonth, ZonedDateTime from) {
        LocalDate d = from.toLocalDate();
        ZonedDateTime c = d.atTime(RUN_AT).atZone(from.getZone());
        if ("WEEKLY".equals(frequency)) {
            DayOfWeek want = DayOfWeek.of(dayOfWeek);
            while (c.getDayOfWeek() != want || !c.isAfter(from)) c = c.plusDays(1);
        } else {
            c = d.withDayOfMonth(dayOfMonth).atTime(RUN_AT).atZone(from.getZone());
            if (!c.isAfter(from)) c = d.plusMonths(1).withDayOfMonth(dayOfMonth).atTime(RUN_AT).atZone(from.getZone());
        }
        return c.toInstant();
    }

    private static Instant nextRun(String frequency, Integer dow, Integer dom) {
        return nextRun(frequency, dow, dom, ZonedDateTime.now(MatterService.FIRM_ZONE));
    }

    // ---- managing schedules -----------------------------------------------------------------------------------

    private static boolean mayView(String kind) {
        return CurrentUser.has(AUTHORITY.getOrDefault(kind, "NONE"));
    }

    private static void requireView(String kind) {
        if (!mayView(kind)) throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "You may not use this report");
    }

    @Transactional
    public Schedule create(ScheduleRequest req) {
        String kind = req.kind().toLowerCase(), format = req.format().toLowerCase(), freq = req.frequency().toUpperCase();
        if (!AUTHORITY.containsKey(kind)) throw ApiException.badRequest("INVALID_REPORT", "Unknown report");
        requireView(kind);
        if (!FORMATS.contains(format)) throw ApiException.badRequest("INVALID_FORMAT", "Choose Excel, PDF or CSV");
        if (freq.equals("WEEKLY") ? req.dayOfWeek() == null : !freq.equals("MONTHLY") || req.dayOfMonth() == null) {
            throw ApiException.badRequest("INVALID_SCHEDULE", freq.equals("WEEKLY") ? "Choose the day of the week" : "Choose weekly or monthly, and the day of the month (1 to 28)");
        }
        Integer dow = freq.equals("WEEKLY") ? req.dayOfWeek() : null, dom = freq.equals("MONTHLY") ? req.dayOfMonth() : null;
        UUID id = jdbc.queryForObject("""
                insert into report_schedules (name, report_kind, format, frequency, day_of_week, day_of_month, next_run_at, created_by)
                values (?, ?, ?, ?, ?, ?, ?, ?) returning id""", UUID.class, req.name().trim(), kind, format, freq, dow, dom,
                Timestamp.from(nextRun(freq, dow, dom)), CurrentUser.require().id());
        audit.record("REPORT_SCHEDULED", "REPORT_SCHEDULE", id.toString(), Map.of("kind", kind, "format", format, "frequency", freq));
        return get(id);
    }

    @Transactional(readOnly = true)
    public List<Schedule> list() {
        return query("order by s.created_at desc").stream().filter(s -> mayView(s.kind())).toList();
    }

    @Transactional
    public Schedule setActive(UUID id, boolean active) {
        Schedule s = manageable(id);
        jdbc.update("update report_schedules set active = ?, next_run_at = ? where id = ?", active,
                Timestamp.from(nextRun(s.frequency(), s.dayOfWeek(), s.dayOfMonth())), id);
        audit.record(active ? "REPORT_SCHEDULE_RESUMED" : "REPORT_SCHEDULE_PAUSED", "REPORT_SCHEDULE", id.toString(), null);
        return get(id);
    }

    @Transactional
    public void delete(UUID id) {
        manageable(id);
        List<String> keys = jdbc.query("select storage_key from generated_reports where schedule_id = ?", (rs, i) -> rs.getString(1), id);
        jdbc.update("delete from report_schedules where id = ?", id);
        audit.record("REPORT_SCHEDULE_DELETED", "REPORT_SCHEDULE", id.toString(), null);
        keys.forEach(this::deleteQuietly);
    }

    private Schedule manageable(UUID id) {
        Schedule s = get(id);
        requireView(s.kind());
        if (!s.canManage()) throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Only the person who made a schedule, or an administrator, can change it");
        return s;
    }

    private Schedule get(UUID id) {
        return query("where s.id = ?", id).stream().findFirst().filter(s -> mayView(s.kind())).orElseThrow(() -> ApiException.notFound("Schedule"));
    }

    private List<Schedule> query(String tail, Object... args) {
        UUID me = CurrentUser.require().id();
        boolean admin = CurrentUser.has("SETTINGS_MANAGE");
        return jdbc.query("""
                select s.id, s.name, s.report_kind, s.format, s.frequency, s.day_of_week, s.day_of_month, s.active, s.next_run_at,
                       s.last_run_at, s.last_error, u.full_name, s.created_by
                from report_schedules s join users u on u.id = s.created_by
                """ + tail, (rs, i) -> new Schedule(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
                (Integer) rs.getObject(6), (Integer) rs.getObject(7), rs.getBoolean(8), rs.getTimestamp(9).toInstant(),
                rs.getTimestamp(10) == null ? null : rs.getTimestamp(10).toInstant(), rs.getString(11), rs.getString(12),
                admin || me.equals(rs.getObject(13, UUID.class))), args);
    }

    // ---- producing files --------------------------------------------------------------------------------------

    /** Produces the file now, outside the schedule (for checking a schedule works). */
    public GeneratedFile runNow(UUID id) {
        Schedule s = manageable(id);
        UUID file = generate(s.id(), s.name(), s.kind(), s.format());
        return files(null).stream().filter(f -> f.id().equals(file)).findFirst().orElseThrow();
    }

    /** Every 15 minutes: produce the files of schedules that have come due. */
    @Scheduled(initialDelayString = "PT2M", fixedDelayString = "PT15M")
    public void runDue() {
        var due = jdbc.query("select id, name, report_kind, format, frequency, day_of_week, day_of_month, next_run_at from report_schedules "
                        + "where active and next_run_at <= now() order by next_run_at limit 50",
                (rs, i) -> new Object[] {rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
                        rs.getObject(6), rs.getObject(7), rs.getTimestamp(8)});
        for (Object[] d : due) {
            Instant next = nextRun((String) d[4], (Integer) d[5], (Integer) d[6]);
            // Claim the run: only one server's update matches the old next_run_at.
            int claimed = jdbc.update("update report_schedules set next_run_at = ? where id = ? and next_run_at = ?",
                    Timestamp.from(next), d[0], d[7]);
            if (claimed != 1) continue;
            try {
                generate((UUID) d[0], (String) d[1], (String) d[2], (String) d[3]);
            } catch (ApiException e) {
                // already logged and recorded on the schedule; carry on with the others
            }
        }
    }

    private UUID generate(UUID scheduleId, String name, String kind, String format) {
        try {
            Report report = switch (kind) {
                case "operations" -> reports.operations();
                case "finance" -> reports.finance();
                default -> reports.staff();
            };
            byte[] bytes = switch (format) {
                case "xlsx" -> ReportExporter.xlsx(kind, report);
                case "pdf" -> ReportExporter.pdf(kind, report);
                default -> ReportController.toCsv(report).getBytes(StandardCharsets.UTF_8);
            };
            String key = UUID.randomUUID().toString();
            storage.store(key, bytes);
            String filename = kind + "-report-" + LocalDate.now(MatterService.FIRM_ZONE) + "." + format;
            UUID id;
            try {
                id = jdbc.queryForObject("insert into generated_reports (schedule_id, report_kind, format, filename, storage_key, size_bytes) "
                        + "values (?, ?, ?, ?, ?, ?) returning id", UUID.class, scheduleId, kind, format, filename, key, bytes.length);
            } catch (RuntimeException e) {
                deleteQuietly(key); // the schedule was deleted while this ran
                throw e;
            }
            jdbc.update("update report_schedules set last_run_at = now(), last_error = null where id = ?", scheduleId);
            prune(scheduleId);
            audit.record("REPORT_GENERATED", "REPORT_SCHEDULE", scheduleId.toString(), Map.of("kind", kind, "format", format));
            return id;
        } catch (IOException | RuntimeException e) {
            log.error("Scheduled report '{}' failed", name, e);
            jdbc.update("update report_schedules set last_error = ? where id = ?", "The last run failed; the system will try again at the next scheduled time.", scheduleId);
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "REPORT_FAILED", "The report could not be produced");
        }
    }

    private void prune(UUID scheduleId) {
        List<String> old = jdbc.query("select storage_key from generated_reports where schedule_id = ? order by generated_at desc offset ?",
                (rs, i) -> rs.getString(1), scheduleId, KEEP);
        for (String key : old) {
            jdbc.update("delete from generated_reports where storage_key = ?", key);
            deleteQuietly(key);
        }
    }

    private void deleteQuietly(String key) {
        try {
            storage.delete(key);
        } catch (IOException e) {
            log.error("Could not delete stored report file {}; remove it by hand", key, e);
        }
    }

    // ---- the files --------------------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<GeneratedFile> files(UUID scheduleId) {
        return jdbc.query("""
                select g.id, g.schedule_id, s.name, g.report_kind, g.format, g.filename, g.size_bytes, g.generated_at
                from generated_reports g join report_schedules s on s.id = g.schedule_id
                where (?::uuid is null or g.schedule_id = ?::uuid) order by g.generated_at desc limit 200
                """, (rs, i) -> new GeneratedFile(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3), rs.getString(4),
                rs.getString(5), rs.getString(6), rs.getLong(7), rs.getTimestamp(8).toInstant()), scheduleId, scheduleId)
                .stream().filter(f -> mayView(f.kind())).toList();
    }

    @Transactional // writes the audit entry, so not read-only
    public Download download(UUID fileId) {
        var row = jdbc.query("select report_kind, format, filename, storage_key from generated_reports where id = ?",
                (rs, i) -> new String[] {rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)}, fileId).stream().findFirst()
                .orElseThrow(() -> ApiException.notFound("Report file"));
        if (!mayView(row[0])) throw ApiException.notFound("Report file");
        try {
            audit.record("REPORT_DOWNLOADED", "REPORT", row[2], Map.of("kind", row[0], "format", row[1]));
            String type = switch (row[1]) {
                case "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
                case "pdf" -> "application/pdf";
                default -> "text/csv; charset=UTF-8";
            };
            return new Download(row[2], type, storage.open(row[3]));
        } catch (IOException e) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "STORAGE_ERROR", "The file is currently unavailable");
        }
    }
}
