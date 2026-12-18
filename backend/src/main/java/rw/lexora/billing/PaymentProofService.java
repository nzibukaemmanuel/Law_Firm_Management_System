package rw.lexora.billing;

import java.io.IOException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import rw.lexora.audit.AuditService;
import rw.lexora.billing.BillingDtos.InvoiceDetail;
import rw.lexora.common.api.ApiException;
import rw.lexora.documents.DocumentService.FileContent;
import rw.lexora.documents.DocumentStorage;
import rw.lexora.documents.FileValidator;
import rw.lexora.identity.security.CurrentUser;

/**
 * Proof of a payment: the bank slip or Mobile Money screenshot the person who recorded it holds. The file is checked like
 * any upload (type, size, content) and kept in private storage; staff who may see the invoice may open it.
 */
@Service
@Transactional
public class PaymentProofService {
    static final int MAX_PER_PAYMENT = 3;

    private final JdbcTemplate jdbc;
    private final DocumentStorage storage;
    private final FileValidator validator;
    private final InvoiceService invoices;
    private final AuditService audit;

    public PaymentProofService(JdbcTemplate jdbc, DocumentStorage storage, FileValidator validator, InvoiceService invoices, AuditService audit) {
        this.jdbc = jdbc;
        this.storage = storage;
        this.validator = validator;
        this.invoices = invoices;
        this.audit = audit;
    }

    /** Keeps one more proof file with a payment and returns the invoice as it now stands. */
    public InvoiceDetail attach(UUID invoiceId, UUID paymentId, MultipartFile file) {
        invoices.get(invoiceId); // not found when the person may not see the invoice
        requireOwnPayment(invoiceId, paymentId);
        if (jdbc.queryForObject("select count(*) from payment_proofs where payment_id = ?", Integer.class, paymentId) >= MAX_PER_PAYMENT) {
            throw ApiException.badRequest("TOO_MANY_PROOFS", "A payment can keep up to " + MAX_PER_PAYMENT + " proof files");
        }
        var v = validator.validate(file);
        String key = UUID.randomUUID().toString();
        try {
            storage.store(key, v.bytes());
        } catch (IOException e) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "STORAGE_ERROR", "The file could not be stored");
        }
        UUID id = jdbc.queryForObject("""
                insert into payment_proofs (payment_id, filename, content_type, size_bytes, sha256, storage_key, uploaded_by)
                values (?, ?, ?, ?, ?, ?, ?) returning id
                """, UUID.class, paymentId, v.filename(), v.contentType(), v.bytes().length, sha256(v.bytes()), key, CurrentUser.require().id());
        audit.record("PAYMENT_PROOF_ADDED", "INVOICE", invoiceId.toString(), Map.of("paymentId", paymentId.toString(), "proofId", id.toString()));
        return invoices.get(invoiceId);
    }

    /** Opens a proof file for staff who may see the invoice. */
    @Transactional(readOnly = true)
    public FileContent open(UUID invoiceId, UUID paymentId, UUID proofId) {
        invoices.get(invoiceId);
        var row = jdbc.query("""
                select pr.storage_key, pr.filename, pr.content_type, pr.size_bytes from payment_proofs pr join payments p on p.id = pr.payment_id
                where pr.id = ? and pr.payment_id = ? and p.invoice_id = ?
                """, (rs, i) -> new Object[] {rs.getString(1), rs.getString(2), rs.getString(3), rs.getLong(4)}, proofId, paymentId, invoiceId)
                .stream().findFirst().orElseThrow(() -> ApiException.notFound("Proof"));
        try {
            audit.record("PAYMENT_PROOF_OPENED", "INVOICE", invoiceId.toString(), Map.of("proofId", proofId.toString()));
            return new FileContent((String) row[1], (String) row[2], (long) row[3], storage.open((String) row[0]));
        } catch (IOException e) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "STORAGE_ERROR", "The file could not be read");
        }
    }

    private void requireOwnPayment(UUID invoiceId, UUID paymentId) {
        Boolean ok = jdbc.queryForObject("""
                select exists (select 1 from payments p where p.id = ? and p.invoice_id = ?
                               and not exists (select 1 from payment_reversals rv where rv.payment_id = p.id))
                """, Boolean.class, paymentId, invoiceId);
        if (!Boolean.TRUE.equals(ok)) throw ApiException.notFound("Payment");
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
