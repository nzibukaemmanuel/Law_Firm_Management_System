-- V25: indexes for the substring searches and list filters that had none.
-- The list screens search with lower(col) LIKE '%term%'. A plain b-tree cannot serve a leading wildcard, so those
-- searches scanned the whole table; trigram (GIN) indexes can. pg_trgm is created in V3.

-- Matters: search by title, reference and case number
CREATE INDEX IF NOT EXISTS ix_matters_title_trgm ON matters USING gin (lower(title) gin_trgm_ops);
CREATE INDEX IF NOT EXISTS ix_matters_reference_trgm ON matters USING gin (lower(reference) gin_trgm_ops);
CREATE INDEX IF NOT EXISTS ix_matters_case_number_trgm ON matters USING gin (lower(case_number) gin_trgm_ops)
    WHERE case_number IS NOT NULL;

-- Clients: reference and email are searched with a leading wildcard too (display_name already has one in V3)
CREATE INDEX IF NOT EXISTS ix_clients_reference_trgm ON clients USING gin (lower(reference) gin_trgm_ops);
CREATE INDEX IF NOT EXISTS ix_clients_email_trgm ON clients USING gin (lower(email) gin_trgm_ops)
    WHERE email IS NOT NULL;

-- Users: the staff directory and assignee pickers search by name and email
CREATE INDEX IF NOT EXISTS ix_users_full_name_trgm ON users USING gin (lower(full_name) gin_trgm_ops);
CREATE INDEX IF NOT EXISTS ix_users_email_trgm ON users USING gin (lower(email) gin_trgm_ops);

-- Documents: title search (the b-tree on lower(title) cannot serve '%term%')
CREATE INDEX IF NOT EXISTS ix_documents_title_trgm ON documents USING gin (lower(title) gin_trgm_ops);

-- Newest-first listings: the document panel sorts by updated_at, matters and clients by created_at
CREATE INDEX IF NOT EXISTS ix_documents_updated ON documents (updated_at DESC);
CREATE INDEX IF NOT EXISTS ix_matters_created ON matters (created_at DESC);
CREATE INDEX IF NOT EXISTS ix_clients_created ON clients (created_at DESC);

-- Billing lists: newest invoices first, and the unbilled work picked up when drafting an invoice
CREATE INDEX IF NOT EXISTS ix_invoices_created ON invoices (created_at DESC);
CREATE INDEX IF NOT EXISTS ix_time_entries_created ON time_entries (work_date DESC, created_at DESC);
CREATE INDEX IF NOT EXISTS ix_expenses_created ON expenses (incurred_on DESC, created_at DESC);

-- Tasks: the "open, soonest due" ordering used by every task list
CREATE INDEX IF NOT EXISTS ix_tasks_open_due ON tasks (due_date NULLS LAST, created_at DESC)
    WHERE status NOT IN ('DONE', 'CANCELLED');

ANALYZE;
