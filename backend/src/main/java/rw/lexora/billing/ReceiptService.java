package rw.lexora.billing;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rw.lexora.audit.AuditService;
import rw.lexora.billing.ReceiptPdf.Receipt;
import rw.lexora.common.api.ApiException;
import rw.lexora.firm.FirmProfileService;

/** Builds the receipt for one payment. A reversed payment has no receipt: the money no longer counts. */
@Service
@Transactional
public class ReceiptService {
    private final JdbcTemplate jdbc;
    private final FirmProfileService firm;
    private final AuditService audit;
    private final InvoiceService invoices;

    public ReceiptService(JdbcTemplate jdbc, FirmProfileService firm, AuditService audit, InvoiceService invoices) {
        this.jdbc = jdbc;
        this.firm = firm;
        this.audit = audit;
        this.invoices = invoices;
    }

    /** For staff: the invoice must be one the person may see. */
    public byte[] forStaff(UUID invoiceId, UUID paymentId) {
        invoices.get(invoiceId); // not found when the person may not see the invoice
        return render(load(invoiceId, paymentId, null), "STAFF");
    }

    /** For the client: only a payment on one of their own issued invoices. */
    public byte[] forClient(UUID paymentId, UUID clientId) {
        UUID invoiceId = jdbc.query("select invoice_id from payments where id = ?", rs -> rs.next() ? rs.getObject(1, UUID.class) : null, paymentId);
        if (invoiceId == null) throw ApiException.notFound("Receipt");
        return render(load(invoiceId, paymentId, clientId), "CLIENT");
    }

    private Receipt load(UUID invoiceId, UUID paymentId, UUID clientId) {
        var found = jdbc.query("""
                select p.receipt_number, p.paid_on, p.method, p.reference, p.amount, p.withheld_amount, p.wht_certificate,
                       i.invoice_number, i.total, i.balance, coalesce(c.company_name, trim(coalesce(c.first_name,'') || ' ' || coalesce(c.last_name,''))),
                       c.reference, u.full_name, i.status, exists (select 1 from payment_reversals rv where rv.payment_id = p.id)
                from payments p join invoices i on i.id = p.invoice_id join clients c on c.id = i.client_id join users u on u.id = p.recorded_by
                where p.id = ? and p.invoice_id = ? and (?::uuid is null or i.client_id = ?::uuid)
                """, (rs, n) -> new Object[] {new Receipt(rs.getString(1), rs.getDate(2).toLocalDate(), rs.getString(3), rs.getString(4), rs.getLong(5),
                        rs.getLong(6), rs.getString(7), rs.getString(8), rs.getLong(9), "VOID".equals(rs.getString(14)) ? 0 : rs.getLong(10),
                        rs.getString(11), rs.getString(12), rs.getString(13)), rs.getString(14), rs.getBoolean(15)}, paymentId, invoiceId, clientId, clientId)
                .stream().findFirst().orElseThrow(() -> ApiException.notFound("Receipt"));
        if ((boolean) found[2]) throw new ApiException(HttpStatus.CONFLICT, "PAYMENT_REVERSED", "This payment was reversed, so it has no receipt");
        String status = (String) found[1];
        if ("DRAFT".equals(status) || "VOID".equals(status)) throw ApiException.notFound("Receipt");
        return (Receipt) found[0];
    }

    private byte[] render(Receipt r, String who) {
        try {
            byte[] bytes = ReceiptPdf.render(r, firm.get());
            audit.record("PAYMENT_RECEIPT_DOWNLOADED", "PAYMENT", r.number(), Map.of("by", who, "invoice", r.invoiceNumber()));
            return bytes;
        } catch (IOException e) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "PDF_FAILED", "The receipt could not be produced");
        }
    }
}
