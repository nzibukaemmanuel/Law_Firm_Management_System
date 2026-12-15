-- V24: scheduled reports. On the chosen day (06:00 firm time) the server produces the report as a file and keeps it in
-- the app for people who may see that report to download. Nothing is emailed: a report that leaves the app is no
-- longer under its access controls and every download here is audited. The latest 12 files per schedule are kept.
CREATE TABLE report_schedules (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name          VARCHAR(100) NOT NULL,
    report_kind   VARCHAR(12)  NOT NULL CHECK (report_kind IN ('operations','finance','staff')),
    format        VARCHAR(4)   NOT NULL CHECK (format IN ('xlsx','pdf','csv')),
    frequency     VARCHAR(8)   NOT NULL CHECK (frequency IN ('WEEKLY','MONTHLY')),
    day_of_week   INT CHECK (day_of_week BETWEEN 1 AND 7),     -- 1 = Monday
    day_of_month  INT CHECK (day_of_month BETWEEN 1 AND 28),   -- 28 at most, so every month has the day
    active        BOOLEAN      NOT NULL DEFAULT TRUE,
    next_run_at   TIMESTAMPTZ  NOT NULL,
    last_run_at   TIMESTAMPTZ,
    last_error    VARCHAR(300),
    created_by    UUID         NOT NULL REFERENCES users(id),
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CHECK ((frequency = 'WEEKLY' AND day_of_week IS NOT NULL AND day_of_month IS NULL)
        OR (frequency = 'MONTHLY' AND day_of_month IS NOT NULL AND day_of_week IS NULL))
);
CREATE INDEX ix_report_schedules_due ON report_schedules (next_run_at) WHERE active;

CREATE TABLE generated_reports (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    schedule_id   UUID         NOT NULL REFERENCES report_schedules(id) ON DELETE CASCADE,
    report_kind   VARCHAR(12)  NOT NULL,
    format        VARCHAR(4)   NOT NULL,
    filename      VARCHAR(120) NOT NULL,
    storage_key   VARCHAR(200) NOT NULL UNIQUE,
    size_bytes    BIGINT       NOT NULL CHECK (size_bytes >= 0),
    generated_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX ix_generated_reports_schedule ON generated_reports (schedule_id, generated_at DESC);
