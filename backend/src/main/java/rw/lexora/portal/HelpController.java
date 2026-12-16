package rw.lexora.portal;

import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import rw.lexora.common.api.ApiResponse;
import rw.lexora.portal.HelpService.*;

/** Help page data for clients, and the contact card editor for staff. */
@RestController
@RequestMapping("/api/v1")
public class HelpController {
    private final HelpService service;
    private final PortalService portal;

    public HelpController(HelpService service, PortalService portal) {
        this.service = service;
        this.portal = portal;
    }

    @GetMapping("/portal/help")
    @PreAuthorize("hasAuthority('PORTAL_ACCESS')")
    public ApiResponse<Help> help() { return ApiResponse.ok(service.forClient(portal.currentClientId())); }

    @GetMapping("/portal-requests/contact-card")
    @PreAuthorize("hasAuthority('PORTAL_MANAGE')")
    public ApiResponse<Card> card() { return ApiResponse.ok(service.card()); }

    @PutMapping("/portal-requests/contact-card")
    @PreAuthorize("hasAuthority('PORTAL_MANAGE')")
    public ApiResponse<Card> update(@Valid @RequestBody CardRequest req) { return ApiResponse.ok(service.update(req)); }
}
