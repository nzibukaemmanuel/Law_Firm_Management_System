package rw.lexora.documents;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import rw.lexora.audit.AuditService;

/**
 * Scans files that were stored before scanning existed, and re-scans clean ones now and then, because scanner
 * signatures improve over time. An infected version is quarantined: it stays in storage as evidence but can no
 * longer be opened by anyone until an administrator releases it.
 */
@Service
public class DocumentRescanService {
    private static final Logger log = LoggerFactory.getLogger(DocumentRescanService.class);

    public record Result(int scanned, int quarantined, int failed) {}

    private record Item(UUID id, UUID documentId, int versionNo, String key) {}

    private final JdbcTemplate jdbc;
    private final DocumentStorage storage;
    private final VirusScanner scanner;
    private final AuditService audit;
    private final int rescanAfterDays;
    private final int batchSize;

    public DocumentRescanService(JdbcTemplate jdbc, DocumentStorage storage, VirusScanner scanner, AuditService audit,
                                 @Value("${lexora.antivirus.rescan-after-days:7}") int rescanAfterDays,
                                 @Value("${lexora.antivirus.rescan-batch-size:50}") int batchSize) {
        this.jdbc = jdbc;
        this.storage = storage;
        this.scanner = scanner;
        this.audit = audit;
        this.rescanAfterDays = rescanAfterDays;
        this.batchSize = batchSize;
    }

    @Scheduled(initialDelayString = "PT5M", fixedDelayString = "PT1H")
    public void scheduled() {
        if (!scanner.active()) {
            return; // nothing real to scan with (development)
        }
        try {
            runOnce();
        } catch (RuntimeException e) {
            log.warn("Document re-scan failed: {}", e.getMessage());
        }
    }

    /** Scans one batch of the files that most need it (never scanned first, then oldest scan). */
    public Result runOnce() {
        List<Item> items = jdbc.query("""
                select id, document_id, version_no, storage_key from document_versions
                where scan_status = 'UNSCANNED'
                   or (scan_status = 'CLEAN' and scanned_at < now() - make_interval(days => ?))
                order by scanned_at nulls first, uploaded_at
                limit ?
                """, (rs, i) -> new Item(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getInt(3),
                rs.getString(4)), rescanAfterDays, batchSize);
        int scanned = 0, quarantined = 0, failed = 0;
        for (Item item : items) {
            try {
                byte[] bytes;
                try (var in = storage.open(item.key())) {
                    bytes = in.readAllBytes();
                }
                VirusScanner.ScanResult r = scanner.scan(bytes);
                scanned++;
                if (r.clean()) {
                    jdbc.update("update document_versions set scan_status = 'CLEAN', scanned_at = now(), scan_signature = null where id = ?",
                            item.id());
                } else {
                    quarantined++;
                    jdbc.update("update document_versions set scan_status = 'QUARANTINED', scanned_at = now(), scan_signature = ? where id = ?",
                            r.signature(), item.id());
                    audit.write(null, "system", "DOCUMENT_QUARANTINED", "DOCUMENT", item.documentId().toString(), "SUCCESS",
                            Map.of("version", item.versionNo(), "signature", String.valueOf(r.signature())));
                }
            } catch (IOException | RuntimeException e) {
                failed++; // file missing or scanner down: try again on the next run
                log.warn("Could not scan a stored file: {}", e.getClass().getSimpleName());
            }
        }
        return new Result(scanned, quarantined, failed);
    }

    public record QuarantinedFile(UUID versionId, UUID documentId, String title, int versionNo, String filename,
                                  String signature, java.time.Instant quarantinedAt) {}

    public List<QuarantinedFile> quarantined() {
        return jdbc.query("""
                select v.id, v.document_id, d.title, v.version_no, v.original_filename, v.scan_signature, v.scanned_at
                from document_versions v join documents d on d.id = v.document_id
                where v.scan_status = 'QUARANTINED' order by v.scanned_at desc
                """, (rs, i) -> new QuarantinedFile(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                rs.getString(3), rs.getInt(4), rs.getString(5), rs.getString(6), rs.getTimestamp(7).toInstant()));
    }

    /** Releases a file an administrator has judged a false positive. Recorded with the reason. */
    public void release(UUID versionId, String reason) {
        UUID documentId = jdbc.query("select document_id from document_versions where id = ? and scan_status = 'QUARANTINED'",
                rs -> rs.next() ? rs.getObject(1, UUID.class) : null, versionId);
        if (documentId == null) throw rw.lexora.common.api.ApiException.notFound("Quarantined file");
        jdbc.update("update document_versions set scan_status = 'CLEAN', scanned_at = now(), scan_signature = null where id = ?",
                versionId);
        audit.record("DOCUMENT_QUARANTINE_RELEASED", "DOCUMENT", documentId.toString(), Map.of("reason", reason));
    }
}
