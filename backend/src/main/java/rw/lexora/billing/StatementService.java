package rw.lexora.billing;

import java.io.IOException;
import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.audit.AuditService;
import rw.lexora.common.api.ApiException;
import rw.lexora.matters.MatterService;

/** Builds a client's account statement. The caller supplies the client, taken from the signed-in portal user. */
@Service
public class StatementService {
    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final rw.lexora.firm.FirmProfileService firm;

    public StatementService(JdbcTemplate jdbc, AuditService audit, rw.lexora.firm.FirmProfileService firm) {
        this.firm = firm;
        this.jdbc = jdbc;
        this.audit = audit;
    }

    @Transactional
    public byte[] forClient(UUID clientId, LocalDate from, LocalDate to) {
        LocalDate today = LocalDate.now(MatterService.FIRM_ZONE);
        LocalDate end = to == null ? today : to;
        LocalDate start = from == null ? end.minusMonths(12) : from;
        if (start.isAfter(end)) throw ApiException.badRequest("INVALID_DATE", "The start date must be before the end date");
        if (start.isBefore(end.minusYears(10))) throw ApiException.badRequest("INVALID_DATE", "Choose a period of at most 10 years");

        String[] who = jdbc.queryForObject("""
                select coalesce(company_name, trim(coalesce(first_name,'') || ' ' || coalesce(last_name,''))), reference
                from clients where id = ?
                """, (rs, i) -> new String[] {rs.getString(1), rs.getString(2)}, clientId);
        List<StatementPdf.InvoiceLine> invoices = jdbc.query("""
                select i.invoice_number, coalesce(m.reference, '-'), i.issued_on, i.due_date, i.status, i.total, i.credited_amount,
                       i.paid_amount - i.refunded_amount, i.withheld_amount, i.balance
                from invoices i left join matters m on m.id = i.matter_id
                where i.client_id = ? and i.status in ('ISSUED','PARTIALLY_PAID','PAID','CREDITED') and i.issued_on between ? and ?
                order by i.issued_on, i.invoice_number
                """, (rs, i) -> new StatementPdf.InvoiceLine(rs.getString(1), rs.getString(2), rs.getDate(3).toLocalDate(),
                rs.getDate(4) == null ? null : rs.getDate(4).toLocalDate(), rs.getString(5), rs.getLong(6), rs.getLong(7), rs.getLong(8), rs.getLong(9), rs.getLong(10)),
                clientId, Date.valueOf(start), Date.valueOf(end));
        List<StatementPdf.PaymentLine> payments = jdbc.query("""
                select p.paid_on, i.invoice_number, p.method, p.reference, p.amount, p.withheld_amount, p.wht_certificate
                from payments p join invoices i on i.id = p.invoice_id
                where i.client_id = ? and i.status in ('ISSUED','PARTIALLY_PAID','PAID','CREDITED') and i.issued_on between ? and ?
                  and not exists (select 1 from payment_reversals rv where rv.payment_id = p.id)
                order by p.paid_on, i.invoice_number
                """, (rs, i) -> new StatementPdf.PaymentLine(rs.getDate(1).toLocalDate(), rs.getString(2), rs.getString(3),
                rs.getString(4), rs.getLong(5), rs.getLong(6), rs.getString(7)), clientId, Date.valueOf(start), Date.valueOf(end));
        List<StatementPdf.RefundLine> refunds = jdbc.query("""
                select f.refunded_on, i.invoice_number, f.method, f.reference, f.amount
                from refunds f join invoices i on i.id = f.invoice_id
                where i.client_id = ? and i.status in ('ISSUED','PARTIALLY_PAID','PAID','CREDITED') and i.issued_on between ? and ?
                order by f.refunded_on, i.invoice_number
                """, (rs, i) -> new StatementPdf.RefundLine(rs.getDate(1).toLocalDate(), rs.getString(2), rs.getString(3), rs.getString(4), rs.getLong(5)),
                clientId, Date.valueOf(start), Date.valueOf(end));
        try {
            byte[] bytes = StatementPdf.render(firm.get(), who[0], who[1], start, end, today, invoices, payments, refunds);
            audit.record("PORTAL_STATEMENT_DOWNLOADED", "CLIENT", clientId.toString(), Map.of("from", start.toString(), "to", end.toString()));
            return bytes;
        } catch (IOException e) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "PDF_FAILED", "The statement could not be produced");
        }
    }
}
