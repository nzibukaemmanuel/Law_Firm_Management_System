package rw.lexora.notification;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import rw.lexora.common.api.ApiResponse;
import rw.lexora.identity.security.CurrentUser;
import rw.lexora.notification.StaffDigestService.Prefs;

/** A staff member chooses how they get the morning summary. Portal clients have no such summary. */
@RestController
@RequestMapping("/api/v1/account/digest")
public class StaffDigestController {
    public record Choice(boolean email, boolean sms) {}

    private final StaffDigestService service;

    public StaffDigestController(StaffDigestService service) { this.service = service; }

    @GetMapping
    @PreAuthorize("isAuthenticated() and !hasAuthority('PORTAL_ACCESS')")
    public ApiResponse<Prefs> get() { return ApiResponse.ok(service.prefs(CurrentUser.require().id())); }

    @PutMapping
    @PreAuthorize("isAuthenticated() and !hasAuthority('PORTAL_ACCESS')")
    public ApiResponse<Prefs> save(@RequestBody Choice c) { return ApiResponse.ok(service.save(CurrentUser.require().id(), c.email(), c.sms())); }
}
