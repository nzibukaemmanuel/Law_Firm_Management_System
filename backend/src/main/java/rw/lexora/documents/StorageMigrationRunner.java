package rw.lexora.documents;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Runs the one-time copy of local documents into the bucket, then stops the application with exit code 0 (all verified) or
 * 1 (something needs attention). Switched on only by LEXORA_STORAGE_MIGRATEFROMLOCAL=true together with STORAGE_TYPE=s3;
 * see docs/CLOUD_STORAGE.md. It never deletes anything.
 */
@Component
@ConditionalOnProperty(name = "lexora.storage.migrate-from-local", havingValue = "true")
public class StorageMigrationRunner implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(StorageMigrationRunner.class);

    private final DocumentStorage target;
    private final JdbcTemplate jdbc;
    private final ApplicationContext context;
    private final String localPath;
    private final String type;

    public StorageMigrationRunner(DocumentStorage target, JdbcTemplate jdbc, ApplicationContext context,
                                  @Value("${lexora.storage.local-path:./data/documents}") String localPath,
                                  @Value("${lexora.storage.type:local}") String type) {
        this.target = target;
        this.jdbc = jdbc;
        this.context = context;
        this.localPath = localPath;
        this.type = type;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        if (!"s3".equalsIgnoreCase(type)) {
            log.error("Storage migration: STORAGE_TYPE must be s3 (it is '{}'). Nothing was copied.", type);
            System.exit(SpringApplication.exit(context, () -> 1));
            return;
        }
        log.info("Storage migration: copying documents from {} into the bucket (nothing will be deleted)", Path.of(localPath).toAbsolutePath());
        var report = new StorageMigrator(Path.of(localPath).toAbsolutePath().normalize(), target).run(referencedKeys());
        log.info("Storage migration finished: {} copied ({} bytes), {} were already there, {} mismatched, {} unreadable, {} referenced by the database but missing everywhere",
                report.copied(), report.bytesCopied(), report.alreadyThere(), report.mismatched().size(), report.unreadable().size(), report.missingEverywhere().size());
        report.mismatched().forEach(k -> log.error("MISMATCH after copy: {}", k));
        report.unreadable().forEach(k -> log.error("UNREADABLE or not stored: {}", k));
        report.missingEverywhere().forEach(k -> log.error("MISSING everywhere (the database points to it): {}", k));
        log.info(report.clean() ? "Everything is in the bucket and verified. You can now keep STORAGE_TYPE=s3 and restart without the migration switch."
                : "Not clean: fix the items above and run it again before switching. The disk copy has not been touched.");
        int code = report.clean() ? 0 : 1;
        System.exit(SpringApplication.exit(context, () -> code));
    }

    /** Every storage key any table refers to. */
    private List<String> referencedKeys() {
        List<String> keys = new ArrayList<>();
        for (String table : jdbc.queryForList("select table_name from information_schema.columns where column_name = 'storage_key' and table_schema = current_schema()", String.class)) {
            keys.addAll(jdbc.queryForList("select storage_key from \"" + table.replace("\"", "") + "\" where storage_key is not null", String.class));
        }
        return keys;
    }
}
