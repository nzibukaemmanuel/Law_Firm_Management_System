package rw.lexora.clients;

import java.nio.charset.StandardCharsets;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import rw.lexora.common.api.ApiResponse;

@RestController
@RequestMapping("/api/v1/clients")
public class ClientImportController {
    private static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private final ClientImportService service;

    public ClientImportController(ClientImportService service) {
        this.service = service;
    }

    @GetMapping("/import-template")
    @PreAuthorize("hasAuthority('CLIENT_IMPORT')")
    public ResponseEntity<byte[]> template() {
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(XLSX))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("lexora-client-import-template.xlsx", StandardCharsets.UTF_8).build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(service.template());
    }

    /** Dry run by default; the caller must pass {@code dryRun=false} explicitly to write anything. */
    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('CLIENT_IMPORT')")
    public ApiResponse<ClientImportService.ImportReport> run(@RequestPart("file") MultipartFile file,
                                                             @RequestParam(defaultValue = "true") boolean dryRun) {
        return ApiResponse.ok(service.run(file, dryRun));
    }
}
