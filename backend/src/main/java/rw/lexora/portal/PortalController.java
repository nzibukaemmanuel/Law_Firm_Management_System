package rw.lexora.portal;

import jakarta.validation.Valid;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import rw.lexora.common.api.ApiResponse;
import rw.lexora.portal.PortalDtos.*;

/** Client-facing API. Only users holding PORTAL_ACCESS (the CLIENT role) can call it; staff cannot. */
@RestController
@RequestMapping("/api/v1/portal")
@PreAuthorize("hasAuthority('PORTAL_ACCESS')")
public class PortalController {
    private final PortalService service;
    private final rw.lexora.billing.InvoiceService invoices;
    private final rw.lexora.billing.StatementService statements;
    private final DocumentRequestService docRequests;
    private final rw.lexora.billing.ReceiptService receipts;
    private final PortalCalendarService calendar;

    public PortalController(PortalService service, rw.lexora.billing.InvoiceService invoices,
                            rw.lexora.billing.StatementService statements, DocumentRequestService docRequests,
                            rw.lexora.billing.ReceiptService receipts, PortalCalendarService calendar) {
        this.calendar = calendar;
        this.receipts = receipts;
        this.service = service;
        this.invoices = invoices;
        this.statements = statements;
        this.docRequests = docRequests;
    }

    @GetMapping("/invoices/{id}/pdf")
    public ResponseEntity<byte[]> invoicePdf(@PathVariable UUID id) {
        return pdf(invoices.pdfForClient(id, service.currentClientId()), "invoice.pdf");
    }

    /** A hearing or appointment of this client as an iCalendar file for their own calendar app. */
    @GetMapping("/events/{id}/calendar.ics")
    public ResponseEntity<byte[]> eventIcs(@PathVariable UUID id) {
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"lexora-event.ics\"")
                .header("X-Content-Type-Options", "nosniff").contentType(MediaType.parseMediaType("text/calendar; charset=utf-8"))
                .body(calendar.ics(id, service.currentClientId()));
    }

    /** The receipt for a payment the firm recorded on one of this client's invoices. */
    @GetMapping("/payments/{id}/receipt.pdf")
    public ResponseEntity<byte[]> receipt(@PathVariable UUID id) {
        return pdf(receipts.forClient(id, service.currentClientId()), "receipt.pdf");
    }

    /** Invoices issued in a period (default: the last 12 months) with what was paid and what is still owed. */
    @GetMapping("/statement.pdf")
    public ResponseEntity<byte[]> statement(@RequestParam(required = false) java.time.LocalDate from,
                                            @RequestParam(required = false) java.time.LocalDate to) {
        return pdf(statements.forClient(service.currentClientId(), from, to), "account-statement.pdf");
    }

    private static ResponseEntity<byte[]> pdf(byte[] bytes, String filename) {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(filename).build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store").header("X-Content-Type-Options", "nosniff")
                .contentLength(bytes.length).body(bytes);
    }

    /** Documents the firm has asked this client for. */
    @GetMapping("/document-requests")
    public ApiResponse<List<DocumentRequestService.Item>> documentRequests() {
        return ApiResponse.ok(docRequests.openFor(service.currentClientId()));
    }

    @GetMapping("/me")
    public ApiResponse<Me> me() { return ApiResponse.ok(service.me()); }

    @GetMapping("/funds")
    public ApiResponse<Funds> funds() { return ApiResponse.ok(service.funds()); }

    @GetMapping("/home")
    public ApiResponse<Home> home() { return ApiResponse.ok(service.home()); }

    @GetMapping("/matters")
    public ApiResponse<List<PortalMatter>> matters() { return ApiResponse.ok(service.matters()); }

    @GetMapping("/matters/{id}/progress")
    public ApiResponse<List<ClientUpdateService.ProgressItem>> progress(@PathVariable UUID id) {
        return ApiResponse.ok(service.progress(id));
    }

    @GetMapping("/documents")
    public ApiResponse<List<PortalDocument>> documents() { return ApiResponse.ok(service.documents()); }

    @GetMapping("/documents/{id}/download")
    public ResponseEntity<InputStreamResource> download(@PathVariable UUID id) {
        var c = service.download(id);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(c.filename(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .contentLength(c.size())
                .body(new InputStreamResource(c.stream()));
    }

    @GetMapping("/invoices")
    public ApiResponse<List<PortalInvoice>> invoices() { return ApiResponse.ok(service.invoices()); }

    @GetMapping("/messages")
    public ApiResponse<List<Message>> messages() {
        List<Message> list = service.messages();
        service.markRead();
        return ApiResponse.ok(list);
    }

    @PostMapping(value = "/messages/{messageId}/attachments", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Attachment> attach(@PathVariable UUID messageId, @RequestPart("file") org.springframework.web.multipart.MultipartFile file) {
        return ApiResponse.ok(service.attach(messageId, file));
    }

    @GetMapping("/messages/attachments/{id}")
    public ResponseEntity<InputStreamResource> attachment(@PathVariable UUID id) {
        return file(service.attachment(id));
    }

    static ResponseEntity<InputStreamResource> file(rw.lexora.documents.DocumentService.FileContent c) {
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(c.filename(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .contentLength(c.size())
                .body(new InputStreamResource(c.stream()));
    }

    @PostMapping("/messages")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Message> send(@Valid @RequestBody MessageRequest req) { return ApiResponse.ok(service.send(req)); }
}
