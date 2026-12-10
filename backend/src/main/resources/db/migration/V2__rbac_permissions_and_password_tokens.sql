-- V2: permission catalogue, default role-permission mapping, password reset / invite tokens.

CREATE TABLE password_tokens (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id    UUID        NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token_hash VARCHAR(64) NOT NULL UNIQUE,            -- SHA-256 hex; raw token is never stored
    purpose    VARCHAR(10) NOT NULL CHECK (purpose IN ('RESET', 'INVITE')),
    expires_at TIMESTAMPTZ NOT NULL,
    used_at    TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX ix_password_tokens_user ON password_tokens (user_id);

INSERT INTO permissions (code, module, description) VALUES
 ('DASHBOARD_VIEW',      'DASHBOARD',      'View the personal dashboard'),
 ('FIRM_DASHBOARD_VIEW', 'DASHBOARD',      'View firm-wide dashboards'),
 ('CLIENT_READ',         'CLIENTS',        'View client records'),
 ('CLIENT_WRITE',        'CLIENTS',        'Create and edit clients'),
 ('CLIENT_ARCHIVE',      'CLIENTS',        'Archive clients'),
 ('CONFLICT_CHECK',      'CONFLICTS',      'Run conflict-of-interest searches'),
 ('CONFLICT_REVIEW',     'CONFLICTS',      'Record conflict review decisions'),
 ('MATTER_READ',         'MATTERS',        'View assigned or authorized matters'),
 ('MATTER_READ_ALL',     'MATTERS',        'View all matters firm-wide'),
 ('MATTER_WRITE',        'MATTERS',        'Create and edit matters'),
 ('MATTER_ASSIGN',       'MATTERS',        'Assign lawyers to matters'),
 ('DOCUMENT_READ',       'DOCUMENTS',      'View and download authorized documents'),
 ('DOCUMENT_WRITE',      'DOCUMENTS',      'Upload and manage documents'),
 ('DOCUMENT_SHARE',      'DOCUMENTS',      'Share documents with clients'),
 ('CALENDAR_READ',       'CALENDAR',       'View appointments, hearings and deadlines'),
 ('CALENDAR_WRITE',      'CALENDAR',       'Manage appointments, hearings and deadlines'),
 ('TASK_READ',           'TASKS',          'View tasks'),
 ('TASK_WRITE',          'TASKS',          'Create and assign tasks'),
 ('BILLING_READ',        'BILLING',        'View invoices and payments'),
 ('BILLING_WRITE',       'BILLING',        'Create and adjust invoices'),
 ('PAYMENT_RECORD',      'BILLING',        'Record and reconcile payments'),
 ('EXPENSE_WRITE',       'BILLING',        'Record expenses'),
 ('STAFF_READ',          'STAFF',          'View staff and departments'),
 ('STAFF_WRITE',         'STAFF',          'Manage staff and departments'),
 ('COMMUNICATION_SEND',  'COMMUNICATIONS', 'Send messages and announcements'),
 ('REPORT_OPERATIONS',   'REPORTS',        'View operational reports'),
 ('REPORT_FINANCE',      'REPORTS',        'View financial reports'),
 ('REPORT_STAFF',        'REPORTS',        'View staff reports'),
 ('USER_READ',           'ADMINISTRATION', 'View user accounts'),
 ('USER_MANAGE',         'ADMINISTRATION', 'Create and manage user accounts'),
 ('ROLE_MANAGE',         'ADMINISTRATION', 'Manage roles and permissions'),
 ('AUDIT_READ',          'ADMINISTRATION', 'View audit logs'),
 ('SETTINGS_MANAGE',     'ADMINISTRATION', 'Manage system settings'),
 ('PORTAL_ACCESS',       'PORTAL',         'Use the client portal');

-- Default permissions per system role. Administrators can change these without code changes.
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
JOIN permissions p ON p.code = ANY (
  CASE r.code
    WHEN 'MANAGING_PARTNER' THEN ARRAY['DASHBOARD_VIEW','FIRM_DASHBOARD_VIEW','CLIENT_READ','CONFLICT_REVIEW',
        'MATTER_READ','MATTER_READ_ALL','MATTER_ASSIGN','DOCUMENT_READ','CALENDAR_READ','TASK_READ','BILLING_READ',
        'STAFF_READ','REPORT_OPERATIONS','REPORT_FINANCE','REPORT_STAFF','AUDIT_READ']
    WHEN 'ADMINISTRATOR' THEN ARRAY['DASHBOARD_VIEW','USER_READ','USER_MANAGE','ROLE_MANAGE','STAFF_READ',
        'STAFF_WRITE','SETTINGS_MANAGE','AUDIT_READ','COMMUNICATION_SEND']
    WHEN 'LAWYER' THEN ARRAY['DASHBOARD_VIEW','CLIENT_READ','CLIENT_WRITE','CONFLICT_CHECK','MATTER_READ',
        'MATTER_WRITE','DOCUMENT_READ','DOCUMENT_WRITE','DOCUMENT_SHARE','CALENDAR_READ','CALENDAR_WRITE',
        'TASK_READ','TASK_WRITE','BILLING_READ','STAFF_READ','COMMUNICATION_SEND']
    WHEN 'RECEPTIONIST' THEN ARRAY['DASHBOARD_VIEW','CLIENT_READ','CLIENT_WRITE','CALENDAR_READ','CALENDAR_WRITE',
        'COMMUNICATION_SEND']
    WHEN 'ACCOUNTANT' THEN ARRAY['DASHBOARD_VIEW','CLIENT_READ','BILLING_READ','BILLING_WRITE','PAYMENT_RECORD',
        'EXPENSE_WRITE','REPORT_FINANCE']
    WHEN 'CLIENT' THEN ARRAY['PORTAL_ACCESS']
    ELSE ARRAY[]::text[]
  END);
