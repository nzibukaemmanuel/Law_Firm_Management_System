package rw.lexora.portal;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import rw.lexora.common.api.ApiResponse;
import rw.lexora.identity.security.CurrentUser;
import rw.lexora.portal.ClientSmsService.*;

/** A portal client confirms their own phone and chooses which texts they get. The provider's STOP reply comes in at /sms/inbound. */
@RestController
@RequestMapping("/api/v1")
public class ClientSmsController {
    public record PhoneRequest(String phone) {}

    public record CodeRequest(String code) {}

    private final ClientSmsService service;

    public ClientSmsController(ClientSmsService service) { this.service = service; }

    @GetMapping("/portal/sms")
    @PreAuthorize("hasAuthority('PORTAL_ACCESS')")
    public ApiResponse<View> view() { return ApiResponse.ok(service.view(CurrentUser.require().id())); }

    @PostMapping("/portal/sms/phone")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('PORTAL_ACCESS')")
    public void requestCode(@RequestBody PhoneRequest req) { service.requestCode(CurrentUser.require().id(), req.phone()); }

    @PostMapping("/portal/sms/phone/confirm")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('PORTAL_ACCESS')")
    public void confirm(@RequestBody CodeRequest req) { service.confirm(CurrentUser.require().id(), req.code()); }

    @DeleteMapping("/portal/sms/phone")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('PORTAL_ACCESS')")
    public void remove() { service.removePhone(CurrentUser.require().id()); }

    @PutMapping("/portal/sms/preferences")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('PORTAL_ACCESS')")
    public void save(@RequestBody Groups groups) { service.saveGroups(CurrentUser.require().id(), groups); }

    /** Counts for the administrator: how many texts went out today, failed, were held back by a cap or are waiting for morning. */
    @GetMapping("/admin/sms")
    @PreAuthorize("hasAuthority('SETTINGS_MANAGE')")
    public ApiResponse<Counts> counts() { return ApiResponse.ok(service.counts()); }

    /** Called by the SMS provider with the client's reply. Protected by a secret in the URL; without a configured secret it is closed. */
    @PostMapping("/sms/inbound")
    public ResponseEntity<Void> inbound(@RequestParam(required = false) String key, @RequestParam(required = false) String from,
                                        @RequestParam(required = false) String text) {
        return service.inbound(key, from, text) ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }
}
