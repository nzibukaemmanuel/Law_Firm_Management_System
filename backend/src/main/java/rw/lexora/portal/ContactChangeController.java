package rw.lexora.portal;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import rw.lexora.common.api.ApiResponse;
import rw.lexora.identity.security.CurrentUser;
import rw.lexora.portal.ContactChangeService.*;

/** Contact detail changes: the client asks, staff decide. */
@RestController
@RequestMapping("/api/v1")
public class ContactChangeController {
    public record RejectRequest(@NotBlank @Size(max = 500) String reason) {}

    private final ContactChangeService service;
    private final PortalService portal;

    public ContactChangeController(ContactChangeService service, PortalService portal) {
        this.service = service;
        this.portal = portal;
    }

    @GetMapping("/portal/contact")
    @PreAuthorize("hasAuthority('PORTAL_ACCESS')")
    public ApiResponse<Mine> mine() { return ApiResponse.ok(service.mine(portal.currentClientId())); }

    @PostMapping("/portal/contact")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('PORTAL_ACCESS')")
    public ApiResponse<Item> submit(@Valid @RequestBody Request req) {
        return ApiResponse.ok(service.submit(portal.currentClientId(), CurrentUser.require().id(), req));
    }

    @PostMapping("/portal/contact/withdraw")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('PORTAL_ACCESS')")
    public void withdraw() { service.withdraw(portal.currentClientId()); }

    @GetMapping("/portal-requests/contact-changes")
    @PreAuthorize("hasAuthority('PORTAL_MANAGE')")
    public ApiResponse<List<Item>> queue() { return ApiResponse.ok(service.queue()); }

    @PostMapping("/portal-requests/contact-changes/{id}/accept")
    @PreAuthorize("hasAuthority('PORTAL_MANAGE')")
    public ApiResponse<Item> accept(@PathVariable UUID id) { return ApiResponse.ok(service.accept(id)); }

    @PostMapping("/portal-requests/contact-changes/{id}/reject")
    @PreAuthorize("hasAuthority('PORTAL_MANAGE')")
    public ApiResponse<Item> reject(@PathVariable UUID id, @Valid @RequestBody RejectRequest req) {
        return ApiResponse.ok(service.reject(id, req.reason()));
    }
}
