package rw.lexora.system;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import rw.lexora.documents.DocumentStorage;
import rw.lexora.documents.OfficePreviewConverter;
import rw.lexora.documents.VirusScanner;
import rw.lexora.notification.MessageSender;

/**
 * Checks the parts of the system the firm depends on and says, in plain words, whether each one is fine. The same
 * checks feed the System status page and the alert emails. Nothing here reads client data.
 */
@Service
public class SystemStatusService {
    public enum State { OK, WARN, DOWN, OFF }

    public record Check(String key, String name, State state, String detail) {}

    private final JdbcTemplate jdbc;
    private final VirusScanner scanner;
    private final MessageSender mail;
    private final OfficePreviewConverter converter;
    private final rw.lexora.identity.security.ResilientRateCounter limiter;
    private final DocumentStorage storage;
    private final String storageType;
    private final String storagePath;

    public SystemStatusService(JdbcTemplate jdbc, VirusScanner scanner, MessageSender mail,
                               OfficePreviewConverter converter, rw.lexora.identity.security.ResilientRateCounter limiter,
                               DocumentStorage storage,
                               @Value("${lexora.storage.type:local}") String storageType,
                               @Value("${lexora.storage.local-path:./data/documents}") String storagePath) {
        this.jdbc = jdbc;
        this.scanner = scanner;
        this.mail = mail;
        this.converter = converter;
        this.limiter = limiter;
        this.storage = storage;
        this.storageType = storageType;
        this.storagePath = storagePath;
    }

    public List<Check> checks() {
        List<Check> out = new ArrayList<>();
        out.add(database());
        out.add(virusScanner());
        out.add(disk());
        out.add(email());
        out.add(converter());
        out.add(rateLimiter());
        out.add(quarantine());
        out.add(backup());
        return out;
    }

    /** The worst state among the checks (OFF does not count as a problem). */
    public static State overall(List<Check> checks) {
        State worst = State.OK;
        for (Check c : checks) {
            if (c.state() == State.DOWN) return State.DOWN;
            if (c.state() == State.WARN) worst = State.WARN;
        }
        return worst;
    }

    private Check database() {
        long started = System.nanoTime();
        try {
            jdbc.queryForObject("select 1", Integer.class);
            long ms = (System.nanoTime() - started) / 1_000_000;
            return ms > 2000 ? new Check("database", "Database", State.WARN, "Answering slowly (" + ms + " ms).")
                    : new Check("database", "Database", State.OK, "Answering in " + ms + " ms.");
        } catch (RuntimeException e) {
            return new Check("database", "Database", State.DOWN, "The database does not answer.");
        }
    }

    private Check virusScanner() {
        if (!scanner.active()) {
            return new Check("scanner", "Virus scanner", State.OFF, "No scanner is set up (development). Uploads are not scanned.");
        }
        return scanner.reachable()
                ? new Check("scanner", "Virus scanner", State.OK, "The scanner answers. Uploads are checked.")
                : new Check("scanner", "Virus scanner", State.DOWN, "The scanner does not answer, so uploads are refused until it is back.");
    }

    private Check disk() {
        if (!"local".equalsIgnoreCase(storageType)) {
            String problem = storage == null ? null : storage.check();
            return problem != null ? new Check("disk", "Document storage", State.DOWN, problem)
                    : new Check("disk", "Document storage", State.OK, "Documents are in cloud storage, and a test file was written and read back. Watch its usage in the provider's console.");
        }
        File dir = new File(storagePath);
        while (dir != null && !dir.exists()) dir = dir.getParentFile();
        if (dir == null || dir.getTotalSpace() <= 0) {
            return new Check("disk", "Document storage", State.WARN, "The free space could not be read.");
        }
        double free = dir.getUsableSpace() * 100.0 / dir.getTotalSpace();
        String detail = String.format("%.0f%% of the disk is free (%.1f GB).", free, dir.getUsableSpace() / 1_073_741_824.0);
        if (free < 5) return new Check("disk", "Document storage", State.DOWN, detail + " Almost full: free space now.");
        if (free < 15) return new Check("disk", "Document storage", State.WARN, detail + " Getting full.");
        return new Check("disk", "Document storage", State.OK, detail);
    }

    private Check email() {
        MessageSender.Status s = mail.status();
        return switch (s.mode()) {
            case "SMTP" -> smtp();
            case "OFF" -> new Check("email", "Email", State.WARN, "No email server is set up: password resets, invitations and alerts are not delivered.");
            case "DEV_LOG" -> new Check("email", "Email", State.OFF, "Development mode: emails are printed, not sent.");
            default -> new Check("email", "Email", State.OK, "Email is set up.");
        };
    }

    /** OK while the queue is clear; WARN when messages are failing or have waited more than an hour. */
    private Check smtp() {
        try {
            Long[] n = jdbc.queryForObject("select count(*) filter (where status = 'FAILED'), count(*) filter (where status = 'PENDING' and attempts > 0 and created_at < now() - interval '1 hour') from email_outbox",
                    (rs, i) -> new Long[]{rs.getLong(1), rs.getLong(2)});
            if (n != null && (n[0] > 0 || n[1] > 0)) {
                return new Check("email", "Email", State.WARN, n[1] + " message(s) are stuck and " + n[0] + " failed. See Administration > Email delivery.");
            }
        } catch (RuntimeException ignored) { /* this check must never hide the rest of the page */ }
        return new Check("email", "Email", State.OK, "Sending through the configured mail server.");
    }

    /** Word, Excel and PowerPoint previews. Not critical: without it people can still download the file. */
    private Check converter() {
        if (!converter.enabled()) {
            return new Check("converter", "Office preview", State.OFF, "No preview converter is set up. Word, Excel and PowerPoint files can be downloaded but not previewed.");
        }
        return converter.reachable()
                ? new Check("converter", "Office preview", State.OK, "The preview converter answers. Word, Excel and PowerPoint files can be previewed.")
                : new Check("converter", "Office preview", State.WARN, "The preview converter does not answer. Office files can still be downloaded, but not previewed, until it is back.");
    }

    /** Sign-in limits are counted in Redis; when Redis is down they fall back to this server's memory, which is weaker. */
    private Check rateLimiter() {
        if (limiter == null || !limiter.usesRedis()) return new Check("ratelimit", "Sign-in limits", State.OFF, "Counted in this server's memory (no Redis). Fine for one server.");
        return limiter.degraded()
                ? new Check("ratelimit", "Sign-in limits", State.WARN, "Redis is not answering, so sign-in limits are counted in this server's memory only.")
                : new Check("ratelimit", "Sign-in limits", State.OK, "Counted in Redis, shared by every server.");
    }

    @Value("${lexora.backup.monitor:false}")
    private boolean backupMonitored;

    /** Backups are made by scripts/backup.sh, which records each success. Warns when they stop. Only watched in production. */
    public Check backup() {
        if (!backupMonitored) return new Check("backup", "Backups", State.OFF, "Backups are not watched here (development).");
        java.sql.Timestamp last = jdbc.queryForObject("select max(taken_at) from backup_log", java.sql.Timestamp.class);
        if (last == null) return new Check("backup", "Backups", State.WARN, "No backup has been recorded yet. Run scripts/backup.sh and schedule it every night.");
        long hours = java.time.Duration.between(last.toInstant(), java.time.Instant.now()).toHours();
        String when = hours < 1 ? "less than an hour ago" : hours + " hour(s) ago";
        if (hours >= 72) return new Check("backup", "Backups", State.DOWN, "The last backup was " + when + ". Take one now and check the nightly schedule.");
        if (hours >= 36) return new Check("backup", "Backups", State.WARN, "The last backup was " + when + ". A nightly backup should be under 26 hours old.");
        return new Check("backup", "Backups", State.OK, "The last backup was " + when + ".");
    }

    private Check quarantine() {
        Integer n = jdbc.queryForObject("select count(*) from document_versions where scan_status = 'QUARANTINED'", Integer.class);
        int count = n == null ? 0 : n;
        return count == 0 ? new Check("quarantine", "Quarantined files", State.OK, "No file is in quarantine.")
                : new Check("quarantine", "Quarantined files", State.WARN,
                count + (count == 1 ? " file was" : " files were") + " found to contain malware. Review them under Administration.");
    }
}
