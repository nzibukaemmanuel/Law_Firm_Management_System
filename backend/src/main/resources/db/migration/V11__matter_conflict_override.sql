-- V11: a matter normally opens with a cleared conflict check. A partner may open one without a check,
-- but must give a reason, and the reason and the person are kept on the matter.
ALTER TABLE matters
    ADD COLUMN conflict_override_reason TEXT,
    ADD COLUMN conflict_override_by UUID REFERENCES users(id);

-- Partners must be able to open a matter to use the override. Editing still needs an assignment to the matter.
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p ON p.code = 'MATTER_WRITE'
WHERE r.code = 'MANAGING_PARTNER';
