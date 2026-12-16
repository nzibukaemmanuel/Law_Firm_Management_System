package rw.lexora.portal;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import rw.lexora.common.api.ApiResponse;
import rw.lexora.portal.FeedbackService.*;

/** Satisfaction survey: the client answers after a matter closes; staff read the results. */
@RestController
@RequestMapping("/api/v1")
public class FeedbackController {
    private final FeedbackService service;
    private final PortalService portal;

    public FeedbackController(FeedbackService service, PortalService portal) {
        this.service = service;
        this.portal = portal;
    }

    @GetMapping("/portal/feedback/pending")
    @PreAuthorize("hasAuthority('PORTAL_ACCESS')")
    public ApiResponse<List<Pending>> pending() { return ApiResponse.ok(service.pending(portal.currentClientId())); }

    @PostMapping("/portal/matters/{matterId}/feedback")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('PORTAL_ACCESS')")
    public void answer(@PathVariable UUID matterId, @Valid @RequestBody Answer req) { service.answer(portal.currentClientId(), matterId, req); }

    @PostMapping("/portal/matters/{matterId}/feedback/skip")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('PORTAL_ACCESS')")
    public void skip(@PathVariable UUID matterId) { service.skip(portal.currentClientId(), matterId); }

    @GetMapping("/portal-requests/feedback")
    @PreAuthorize("hasAuthority('PORTAL_MANAGE')")
    public ApiResponse<Summary> summary() { return ApiResponse.ok(service.summary()); }
}
