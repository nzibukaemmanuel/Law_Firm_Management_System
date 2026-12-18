-- V47: reversing a payment is a sensitive action that can wait for a second person's approval.
ALTER TABLE approval_requests DROP CONSTRAINT approval_requests_action_check;
ALTER TABLE approval_requests ADD CONSTRAINT approval_requests_action_check
    CHECK (action IN ('CREDIT_NOTE','REFUND','INVOICE_VOID','TRUST_WITHDRAWAL','TRUST_TRANSFER','TRUST_REVERSAL','DOCUMENT_DISPOSAL','CLIENT_DELETE','PORTAL_ERASE','PAYMENT_REVERSAL'));
