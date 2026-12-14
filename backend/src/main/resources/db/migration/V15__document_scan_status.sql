-- Result of the latest virus scan of each stored file version. A quarantined version cannot be opened.
ALTER TABLE document_versions
    ADD COLUMN scan_status    VARCHAR(12) NOT NULL DEFAULT 'UNSCANNED'
        CHECK (scan_status IN ('UNSCANNED', 'CLEAN', 'QUARANTINED')),
    ADD COLUMN scanned_at     TIMESTAMPTZ,
    ADD COLUMN scan_signature VARCHAR(200);
CREATE INDEX ix_document_versions_scan ON document_versions (scan_status, scanned_at);
