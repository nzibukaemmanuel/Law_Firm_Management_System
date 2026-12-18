package rw.lexora.billing;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import rw.lexora.billing.BillingDtos.*;
import rw.lexora.common.api.ApiResponse;
import rw.lexora.common.api.PageResponse;

@RestController
@RequestMapping("/api/v1/billing")
public class BillingController {
    private final InvoiceService invoices;
    private final TimeExpenseService entries;
    private final PaymentProofService proofs;
    private final ReceiptService receipts;

    public BillingController(InvoiceService invoices, TimeExpenseService entries, PaymentProofService proofs, ReceiptService receipts) {
        this.invoices = invoices;
        this.entries = entries;
        this.proofs = proofs;
        this.receipts = receipts;
    }

    @PostMapping("/time-entries")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('MATTER_WRITE')")
    public ApiResponse<TimeEntry> logTime(@Valid @RequestBody TimeEntryRequest req) {
        return ApiResponse.ok(entries.logTime(req));
    }

    @GetMapping("/time-entries")
    @PreAuthorize("hasAnyAuthority('MATTER_WRITE','BILLING_READ')")
    public ApiResponse<List<TimeEntry>> time(@RequestParam(required = false) UUID matterId,
                                             @RequestParam(defaultValue = "false") boolean unbilled) {
        return ApiResponse.ok(entries.listTime(matterId, unbilled));
    }

    @PostMapping("/expenses")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('EXPENSE_WRITE')")
    public ApiResponse<Expense> addExpense(@Valid @RequestBody ExpenseRequest req) {
        return ApiResponse.ok(entries.addExpense(req));
    }

    @GetMapping("/expenses")
    @PreAuthorize("hasAuthority('BILLING_READ')")
    public ApiResponse<List<Expense>> expenses(@RequestParam(required = false) UUID matterId,
                                               @RequestParam(defaultValue = "false") boolean unbilled) {
        return ApiResponse.ok(entries.listExpenses(matterId, unbilled));
    }

    @GetMapping("/summary")
    @PreAuthorize("hasAnyAuthority('REPORT_FINANCE','BILLING_WRITE')")
    public ApiResponse<Summary> summary() {
        return ApiResponse.ok(invoices.summary());
    }

    @GetMapping("/invoices")
    @PreAuthorize("hasAuthority('BILLING_READ')")
    public ApiResponse<List<InvoiceSummary>> list(@RequestParam(required = false) String status,
                                                  @RequestParam(required = false) UUID matterId) {
        return ApiResponse.ok(invoices.list(status == null ? null : status.toUpperCase(), matterId));
    }

    /** The invoice list with a search box and real paging (page is 0-based, size 1 to 100). */
    @GetMapping("/invoices/page")
    @PreAuthorize("hasAuthority('BILLING_READ')")
    public ApiResponse<PageResponse<InvoiceSummary>> page(@RequestParam(required = false) String status,
                                                          @RequestParam(required = false) UUID matterId,
                                                          @RequestParam(required = false) String q,
                                                          @RequestParam(defaultValue = "0") int page,
                                                          @RequestParam(defaultValue = "10") int size) {
        return ApiResponse.ok(invoices.page(status == null || status.isBlank() ? null : status.toUpperCase(), matterId, q, page, size));
    }

    @GetMapping("/invoices/{id}")
    @PreAuthorize("hasAuthority('BILLING_READ')")
    public ApiResponse<InvoiceDetail> get(@PathVariable UUID id) {
        return ApiResponse.ok(invoices.get(id));
    }

    @GetMapping("/invoices/{id}/pdf")
    @PreAuthorize("hasAuthority('BILLING_READ')")
    public ResponseEntity<byte[]> pdf(@PathVariable UUID id) {
        byte[] bytes = invoices.pdf(id);
        return ResponseEntity.ok().contentType(org.springframework.http.MediaType.APPLICATION_PDF)
                .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION,
                        org.springframework.http.ContentDisposition.attachment().filename("invoice-" + id + ".pdf").build().toString())
                .header("X-Content-Type-Options", "nosniff").body(bytes);
    }

    /** Keeps a bank slip or screenshot with a payment. */
    @PostMapping(value = "/invoices/{id}/payments/{paymentId}/proofs", consumes = org.springframework.http.MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('PAYMENT_RECORD')")
    public ApiResponse<InvoiceDetail> addProof(@PathVariable UUID id, @PathVariable UUID paymentId,
                                               @RequestPart("file") org.springframework.web.multipart.MultipartFile file) {
        return ApiResponse.ok(proofs.attach(id, paymentId, file));
    }

    @GetMapping("/invoices/{id}/payments/{paymentId}/proofs/{proofId}")
    @PreAuthorize("hasAuthority('BILLING_READ')")
    public ResponseEntity<org.springframework.core.io.InputStreamResource> proof(@PathVariable UUID id, @PathVariable UUID paymentId, @PathVariable UUID proofId) {
        var c = proofs.open(id, paymentId, proofId);
        return ResponseEntity.ok().contentType(org.springframework.http.MediaType.APPLICATION_OCTET_STREAM)
                .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION, org.springframework.http.ContentDisposition.attachment()
                        .filename(c.filename(), java.nio.charset.StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff").contentLength(c.size()).body(new org.springframework.core.io.InputStreamResource(c.stream()));
    }

    /** The receipt for one recorded payment. */
    @GetMapping("/invoices/{id}/payments/{paymentId}/receipt.pdf")
    @PreAuthorize("hasAuthority('BILLING_READ')")
    public ResponseEntity<byte[]> receipt(@PathVariable UUID id, @PathVariable UUID paymentId) {
        byte[] bytes = receipts.forStaff(id, paymentId);
        return ResponseEntity.ok().contentType(org.springframework.http.MediaType.APPLICATION_PDF)
                .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION,
                        org.springframework.http.ContentDisposition.attachment().filename("receipt-" + paymentId + ".pdf").build().toString())
                .header("X-Content-Type-Options", "nosniff").body(bytes);
    }

    @PostMapping("/invoices")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('BILLING_WRITE')")
    public ApiResponse<InvoiceDetail> create(@Valid @RequestBody InvoiceRequest req) {
        return ApiResponse.ok(invoices.create(req));
    }

    /** Edit a draft: client, matter, tax rate, due date, notes and its manual lines. An issued invoice is corrected with a credit note. */
    @PutMapping("/invoices/{id}")
    @PreAuthorize("hasAuthority('BILLING_WRITE')")
    public ApiResponse<InvoiceDetail> update(@PathVariable UUID id, @Valid @RequestBody InvoiceRequest req) {
        return ApiResponse.ok(invoices.update(id, req));
    }

    @PostMapping("/invoices/{id}/issue")
    @PreAuthorize("hasAuthority('BILLING_WRITE')")
    public ApiResponse<InvoiceDetail> issue(@PathVariable UUID id) {
        return ApiResponse.ok(invoices.issue(id));
    }

    @PostMapping("/invoices/{id}/void")
    @PreAuthorize("hasAuthority('BILLING_WRITE')")
    public ResponseEntity<ApiResponse<Outcome>> voidIt(@PathVariable UUID id, @Valid @RequestBody VoidRequest req) {
        return reply(invoices.voidInvoice(id, req));
    }

    @PostMapping("/invoices/{id}/credit-notes")
    @PreAuthorize("hasAuthority('BILLING_WRITE')")
    public ResponseEntity<ApiResponse<Outcome>> creditNote(@PathVariable UUID id, @Valid @RequestBody CreditNoteRequest req) {
        return reply(invoices.issueCreditNote(id, req));
    }

    @PostMapping("/invoices/{id}/refunds")
    @PreAuthorize("hasAuthority('PAYMENT_RECORD')")
    public ResponseEntity<ApiResponse<Outcome>> refund(@PathVariable UUID id, @Valid @RequestBody RefundRequest req) {
        return reply(invoices.recordRefund(id, req));
    }

    @PostMapping("/invoices/{id}/payments/{paymentId}/reverse")
    @PreAuthorize("hasAuthority('PAYMENT_RECORD')")
    public ResponseEntity<ApiResponse<Outcome>> reversePayment(@PathVariable UUID id, @PathVariable UUID paymentId,
                                                               @Valid @RequestBody ReversalRequest req) {
        return reply(invoices.reversePayment(id, paymentId, req));
    }

    /** 200 when the action ran; 202 when it now waits for a second person to approve it. */
    private static ResponseEntity<ApiResponse<Outcome>> reply(Outcome o) {
        return ResponseEntity.status(o.approval() == null ? HttpStatus.OK : HttpStatus.ACCEPTED).body(ApiResponse.ok(o));
    }

    /** Has this payment reference been used before? Lets the form warn while the person types. */
    @GetMapping("/payments/reference-check")
    @PreAuthorize("hasAuthority('PAYMENT_RECORD')")
    public ApiResponse<java.util.List<InvoiceService.ReferenceUse>> referenceCheck(@RequestParam String reference) {
        return ApiResponse.ok(invoices.referenceUses(reference));
    }

    /** One payment from a client shared over several of their invoices; all parts are recorded together or not at all. */
    @PostMapping("/payments/split")
    @PreAuthorize("hasAuthority('PAYMENT_RECORD')")
    public ApiResponse<SplitResult> paySplit(@Valid @RequestBody SplitPaymentRequest req) {
        return ApiResponse.ok(invoices.recordSplitPayment(req));
    }

    /** The invoices of a client that still have a balance, for choosing what a payment covers. */
    @GetMapping("/clients/{clientId}/open-invoices")
    @PreAuthorize("hasAuthority('PAYMENT_RECORD')")
    public ApiResponse<List<OpenInvoice>> openInvoices(@PathVariable UUID clientId) {
        return ApiResponse.ok(invoices.openInvoicesOf(clientId));
    }

    @PostMapping("/invoices/{id}/payments")
    @PreAuthorize("hasAuthority('PAYMENT_RECORD')")
    public ApiResponse<InvoiceDetail> pay(@PathVariable UUID id, @Valid @RequestBody PaymentRequest req) {
        return ApiResponse.ok(invoices.recordPayment(id, req));
    }
}
