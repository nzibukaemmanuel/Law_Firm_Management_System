-- V19: public holidays are not working days for leave. Fixed-date Rwandan holidays for 2026 and 2027 are
-- starting values the firm must confirm; movable ones (Good Friday, Easter Monday, Eid, Umuganura) are entered by an administrator.
CREATE TABLE public_holidays (
    holiday_date DATE PRIMARY KEY,
    name         VARCHAR(100) NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);
INSERT INTO public_holidays (holiday_date, name)
SELECT make_date(y, m, d), n
FROM (VALUES (1, 1, 'New Year''s Day'), (1, 2, 'Day after New Year'), (2, 1, 'National Heroes Day'),
             (4, 7, 'Genocide against the Tutsi memorial day'), (5, 1, 'Labour Day'), (7, 1, 'Independence Day'),
             (7, 4, 'Liberation Day'), (8, 15, 'Assumption Day'), (12, 25, 'Christmas Day'), (12, 26, 'Boxing Day')) AS h(m, d, n)
CROSS JOIN (VALUES (2026), (2027)) AS yr(y);
