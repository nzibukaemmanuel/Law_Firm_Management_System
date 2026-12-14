-- V16: staff leave. Entitlements below are starting values the firm must confirm with counsel; administrators can edit them.
INSERT INTO permissions (code, module, description) VALUES
 ('LEAVE_REQUEST', 'LEAVE', 'Request and cancel own leave'),
 ('LEAVE_APPROVE', 'LEAVE', 'See all leave requests and approve or reject them');
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p ON p.code = 'LEAVE_REQUEST'
WHERE r.code IN ('ADMINISTRATOR', 'MANAGING_PARTNER', 'LAWYER', 'RECEPTIONIST', 'ACCOUNTANT');
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p ON p.code = 'LEAVE_APPROVE'
WHERE r.code IN ('ADMINISTRATOR', 'MANAGING_PARTNER');

CREATE TABLE leave_types (
    code        VARCHAR(30) PRIMARY KEY,
    name        VARCHAR(80)  NOT NULL UNIQUE,
    annual_days INT CHECK (annual_days >= 0),      -- working days per calendar year; NULL = not limited
    paid        BOOLEAN      NOT NULL DEFAULT TRUE,
    active      BOOLEAN      NOT NULL DEFAULT TRUE,
    sort_order  INT          NOT NULL DEFAULT 100
);
INSERT INTO leave_types (code, name, annual_days, paid, sort_order) VALUES
 ('ANNUAL',     'Annual leave',     18,   TRUE,  10),
 ('SICK',       'Sick leave',       NULL, TRUE,  20),
 ('MATERNITY',  'Maternity leave',  70,   TRUE,  30),
 ('PATERNITY',  'Paternity leave',  4,    TRUE,  40),
 ('COMPASSIONATE', 'Compassionate leave', 5, TRUE, 50),
 ('UNPAID',     'Unpaid leave',     NULL, FALSE, 60);

CREATE TABLE leave_requests (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id       UUID        NOT NULL REFERENCES users(id),
    leave_type    VARCHAR(30) NOT NULL REFERENCES leave_types(code),
    start_date    DATE        NOT NULL,
    end_date      DATE        NOT NULL,
    days          INT         NOT NULL CHECK (days > 0),
    reason        VARCHAR(500),
    status        VARCHAR(10) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','APPROVED','REJECTED','CANCELLED')),
    decided_by    UUID REFERENCES users(id),
    decided_at    TIMESTAMPTZ,
    decision_note VARCHAR(500),
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK (end_date >= start_date),
    CHECK (extract(year FROM start_date) = extract(year FROM end_date))
);
CREATE INDEX ix_leave_requests_user ON leave_requests (user_id, start_date);
CREATE INDEX ix_leave_requests_status ON leave_requests (status, start_date);
