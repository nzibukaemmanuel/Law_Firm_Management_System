package rw.lexora.portal;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import rw.lexora.audit.AuditService;
import rw.lexora.common.api.ApiResponse;
import rw.lexora.identity.security.CurrentUser;
import rw.lexora.portal.ClientAlertService.Prefs;

/** A portal client chooses which emails they get. Only about their own login. */
@RestController
@RequestMapping("/api/v1/portal/alert-preferences")
@PreAuthorize("hasAuthority('PORTAL_ACCESS')")
public class ClientAlertController {
    private final ClientAlertService service;
    private final AuditService audit;

    public ClientAlertController(ClientAlertService service, AuditService audit) {
        this.service = service;
        this.audit = audit;
    }

    @GetMapping
    public ApiResponse<Prefs> get() { return ApiResponse.ok(service.prefs(CurrentUser.require().id())); }

    @PutMapping
    public ApiResponse<Prefs> put(@RequestBody Prefs req) { return ApiResponse.ok(service.save(CurrentUser.require().id(), req, audit)); }
}
