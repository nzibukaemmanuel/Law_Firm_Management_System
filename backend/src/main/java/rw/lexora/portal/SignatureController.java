package rw.lexora.portal;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import rw.lexora.common.api.ApiResponse;
import rw.lexora.portal.SignatureService.*;

/** Online acceptance of documents: staff ask, the client accepts or declines. */
@RestController
@RequestMapping("/api/v1")
public class SignatureController {
    public record CreateRequest(@jakarta.validation.constraints.NotNull UUID documentId, @Size(max = 500) String message) {}

    public record SignRequest(@NotBlank @Size(min = 3, max = 150) String typedName, @AssertTrue(message = "You must confirm") boolean confirm) {}

    public record DeclineRequest(@NotBlank @Size(max = 500) String reason) {}

    private final SignatureService service;
    private final PortalService portal;

    public SignatureController(SignatureService service, PortalService portal) {
        this.service = service;
        this.portal = portal;
    }

    // staff
    @GetMapping("/clients/{clientId}/signature-requests")
    @PreAuthorize("hasAuthority('CLIENT_READ')")
    public ApiResponse<List<Item>> list(@PathVariable UUID clientId) { return ApiResponse.ok(service.forClient(clientId)); }

    @GetMapping("/clients/{clientId}/signature-requests/candidates")
    @PreAuthorize("hasAuthority('PORTAL_MANAGE')")
    public ApiResponse<List<Candidate>> candidates(@PathVariable UUID clientId) { return ApiResponse.ok(service.candidates(clientId)); }

    @PostMapping("/clients/{clientId}/signature-requests")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('PORTAL_MANAGE')")
    public ApiResponse<Item> create(@PathVariable UUID clientId, @Valid @RequestBody CreateRequest req) {
        return ApiResponse.ok(service.request(clientId, req.documentId(), req.message()));
    }

    @PostMapping("/clients/{clientId}/signature-requests/{id}/cancel")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('PORTAL_MANAGE')")
    public void cancel(@PathVariable UUID clientId, @PathVariable UUID id) { service.cancel(clientId, id); }

    // client
    @GetMapping("/portal/signature-requests")
    @PreAuthorize("hasAuthority('PORTAL_ACCESS')")
    public ApiResponse<List<Item>> mine() { return ApiResponse.ok(service.mine(portal.currentClientId())); }

    @GetMapping("/portal/signature-requests/{id}/document")
    @PreAuthorize("hasAuthority('PORTAL_ACCESS')")
    public ResponseEntity<InputStreamResource> document(@PathVariable UUID id) {
        return PortalController.file(service.document(portal.currentClientId(), id));
    }

    @PostMapping("/portal/signature-requests/{id}/sign")
    @PreAuthorize("hasAuthority('PORTAL_ACCESS')")
    public ApiResponse<Item> sign(@PathVariable UUID id, @Valid @RequestBody SignRequest req) {
        return ApiResponse.ok(service.sign(portal.currentClientId(), id, req.typedName()));
    }

    @PostMapping("/portal/signature-requests/{id}/decline")
    @PreAuthorize("hasAuthority('PORTAL_ACCESS')")
    public ApiResponse<Item> decline(@PathVariable UUID id, @Valid @RequestBody DeclineRequest req) {
        return ApiResponse.ok(service.decline(portal.currentClientId(), id, req.reason()));
    }
}
