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
    private final DocumentRequestService docRequests;

    public PortalController(PortalService service, DocumentRequestService docRequests) {
        this.service = service;
        this.docRequests = docRequests;
    }

    /** Documents the firm has asked this client for. */
    @GetMapping("/document-requests")
    public ApiResponse<List<DocumentRequestService.Item>> documentRequests() {
        return ApiResponse.ok(docRequests.openFor(service.currentClientId()));
    }

    @GetMapping("/me")
    public ApiResponse<Me> me() { return ApiResponse.ok(service.me()); }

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
