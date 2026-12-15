package rw.lexora.documents;

import jakarta.validation.Valid;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import rw.lexora.common.api.ApiException;
import rw.lexora.common.api.ApiResponse;
import rw.lexora.common.api.PageResponse;
import rw.lexora.documents.DocumentDtos.*;

@RestController
@RequestMapping("/api/v1")
public class DocumentController {
    /** Only these types are rendered inline; everything else is forced to download. */
    private static final Set<String> INLINE_TYPES = Set.of("application/pdf", "image/png", "image/jpeg",
            "text/plain", "text/csv"); // text is shown by the app as plain text, never as HTML
    private final DocumentService service;

    public DocumentController(DocumentService service) {
        this.service = service;
    }

    @GetMapping("/documents")
    @PreAuthorize("hasAuthority('DOCUMENT_READ')")
    public ApiResponse<PageResponse<DocumentSummary>> search(@RequestParam(required = false) UUID matterId,
                                                             @RequestParam(required = false) UUID clientId,
                                                             @RequestParam(required = false) String q,
                                                             @RequestParam(defaultValue = "false") boolean includeArchived,
                                                             @RequestParam(defaultValue = "0") int page,
                                                             @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(PageResponse.of(service.search(matterId, clientId, q, includeArchived, page, size)));
    }

    @GetMapping("/documents/{id}")
    @PreAuthorize("hasAuthority('DOCUMENT_READ')")
    public ApiResponse<DocumentDetail> get(@PathVariable UUID id) {
        return ApiResponse.ok(service.get(id));
    }

    @PostMapping(value = "/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('DOCUMENT_WRITE')")
    public ApiResponse<DocumentDetail> upload(@RequestPart("file") MultipartFile file,
                                              @RequestParam String title,
                                              @RequestParam(required = false) UUID matterId,
                                              @RequestParam(required = false) UUID clientId,
                                              @RequestParam(required = false) UUID categoryId,
                                              @RequestParam(required = false) Confidentiality confidentiality,
                                              @RequestParam(required = false) String description) {
        return ApiResponse.ok(service.upload(file, title, matterId, clientId, categoryId, confidentiality, description));
    }

    @PostMapping(value = "/documents/{id}/versions", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('DOCUMENT_WRITE')")
    public ApiResponse<DocumentDetail> addVersion(@PathVariable UUID id, @RequestPart("file") MultipartFile file,
                                                  @RequestParam(required = false) String comment) {
        return ApiResponse.ok(service.addVersion(id, file, comment));
    }

    @PutMapping("/documents/{id}")
    @PreAuthorize("hasAuthority('DOCUMENT_WRITE')")
    public ApiResponse<DocumentDetail> update(@PathVariable UUID id, @Valid @RequestBody UpdateRequest req) {
        return ApiResponse.ok(service.update(id, req));
    }

    @PostMapping("/documents/{id}/share")
    @PreAuthorize("hasAuthority('DOCUMENT_SHARE')")
    public ApiResponse<DocumentDetail> share(@PathVariable UUID id, @RequestBody ShareRequest req) {
        return ApiResponse.ok(service.share(id, req.shared()));
    }

    @PostMapping("/documents/{id}/archive")
    @PreAuthorize("hasAuthority('DOCUMENT_WRITE')")
    public ApiResponse<DocumentDetail> archive(@PathVariable UUID id) {
        return ApiResponse.ok(service.archive(id));
    }

    @PutMapping("/documents/{id}/permissions")
    @PreAuthorize("hasAuthority('DOCUMENT_READ')")
    public ApiResponse<DocumentDetail> permissions(@PathVariable UUID id, @Valid @RequestBody PermissionsRequest req) {
        return ApiResponse.ok(service.setPermissions(id, req.userIds()));
    }

    @GetMapping("/documents/{id}/access-log")
    @PreAuthorize("hasAuthority('DOCUMENT_READ')")
    public ApiResponse<List<AccessLogEntry>> accessLog(@PathVariable UUID id) {
        return ApiResponse.ok(service.accessLog(id));
    }

    @GetMapping("/documents/{id}/download")
    @PreAuthorize("hasAuthority('DOCUMENT_READ')")
    public ResponseEntity<InputStreamResource> download(@PathVariable UUID id,
                                                        @RequestParam(required = false) Integer version) {
        return respond(service.open(id, version, false), false);
    }

    @GetMapping("/documents/{id}/preview")
    @PreAuthorize("hasAuthority('DOCUMENT_READ')")
    public ResponseEntity<InputStreamResource> preview(@PathVariable UUID id,
                                                       @RequestParam(required = false) Integer version) {
        var content = service.open(id, version, true);
        if (!INLINE_TYPES.contains(content.contentType())) {
            try { content.stream().close(); } catch (java.io.IOException ignored) { /* nothing to release */ }
            throw new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "PREVIEW_NOT_SUPPORTED",
                    "This file type cannot be previewed; download it instead");
        }
        return respond(content, true);
    }

    @GetMapping("/document-categories")
    @PreAuthorize("hasAnyAuthority('DOCUMENT_READ','DOCUMENT_WRITE')")
    public ApiResponse<List<CategoryDto>> categories() {
        return ApiResponse.ok(service.categories());
    }

    @GetMapping("/retention-policies")
    @PreAuthorize("hasAnyAuthority('DOCUMENT_WRITE','SETTINGS_MANAGE')")
    public ApiResponse<List<PolicyDto>> policies() {
        return ApiResponse.ok(service.policies());
    }

    @PostMapping("/retention-policies")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('SETTINGS_MANAGE')")
    public ApiResponse<PolicyDto> addPolicy(@Valid @RequestBody PolicyRequest req) {
        return ApiResponse.ok(service.addPolicy(req));
    }

    private static ResponseEntity<InputStreamResource> respond(DocumentService.FileContent c, boolean inline) {
        ContentDisposition disposition = (inline ? ContentDisposition.inline() : ContentDisposition.attachment())
                .filename(c.filename(), StandardCharsets.UTF_8).build();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(inline ? c.contentType() : "application/octet-stream"))
                .contentLength(c.size())
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Security-Policy", "default-src 'none'; sandbox")
                .body(new InputStreamResource(c.stream()));
    }
}
