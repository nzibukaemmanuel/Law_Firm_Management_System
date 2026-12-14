package rw.lexora.documents;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;

/**
 * Stands in when no scanner is configured. That is fine for development and tests. Where scanning is required (the
 * production profile) the application refuses to start rather than quietly store unscanned files.
 */
@Component
@ConditionalOnExpression("'${lexora.antivirus.host:}' == ''")
public class NoVirusScanner implements VirusScanner {
    private static final Logger log = LoggerFactory.getLogger(NoVirusScanner.class);

    public NoVirusScanner(@Value("${lexora.antivirus.required:false}") boolean required) {
        if (required) {
            throw new IllegalStateException("ANTIVIRUS_HOST must be set: virus scanning is required in this environment");
        }
        log.warn("No virus scanner is configured; uploaded files are NOT being scanned");
    }

    @Override
    public boolean active() { return false; }

    @Override
    public ScanResult scan(byte[] content) {
        return ScanResult.ok();
    }
}
