-- One row per successful run of scripts/backup.sh, so System status can warn when backups stop.
CREATE TABLE backup_log (
    id         BIGSERIAL PRIMARY KEY,
    taken_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    db_bytes   BIGINT      NOT NULL DEFAULT 0,
    docs_bytes BIGINT      NOT NULL DEFAULT 0,
    note       VARCHAR(200)
);
CREATE INDEX idx_backup_log_taken ON backup_log (taken_at DESC);
