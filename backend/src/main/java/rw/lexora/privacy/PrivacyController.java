package rw.lexora.privacy;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import rw.lexora.common.api.ApiResponse;
import rw.lexora.privacy.PrivacyService.*;

@RestController
@RequestMapping("/api/v1")
public class PrivacyController {
    private final PrivacyService service;

    public PrivacyController(PrivacyService service) {
        this.service = service;
    }

    @GetMapping("/clients/{id}/consent")
    @PreAuthorize("hasAuthority('CLIENT_READ')")
    public ApiResponse<ConsentView> consent(@PathVariable UUID id) { return ApiResponse.ok(service.consent(id)); }

    @PostMapping("/clients/{id}/consent")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('CLIENT_WRITE')")
    public ApiResponse<ConsentView> record(@PathVariable UUID id, @Valid @RequestBody ConsentRequest req) {
        return ApiResponse.ok(service.recordConsent(id, req));
    }

    @GetMapping("/clients/{id}/data-requests")
    @PreAuthorize("hasAuthority('CLIENT_READ')")
    public ApiResponse<List<DataRequest>> forClient(@PathVariable UUID id) { return ApiResponse.ok(service.requestsFor(id)); }

    @PostMapping("/clients/{id}/data-requests")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('CLIENT_WRITE')")
    public ApiResponse<DataRequest> open(@PathVariable UUID id, @Valid @RequestBody DataRequestCreate req) {
        return ApiResponse.ok(service.openRequest(id, req));
    }

    @GetMapping("/privacy/data-requests")
    @PreAuthorize("hasAuthority('PRIVACY_MANAGE')")
    public ApiResponse<List<DataRequest>> all(@RequestParam(required = false) String status) {
        return ApiResponse.ok(service.requests(status == null ? null : status.toUpperCase()));
    }

    @PostMapping("/privacy/data-requests/{id}/decision")
    @PreAuthorize("hasAuthority('PRIVACY_MANAGE')")
    public ApiResponse<DataRequest> decide(@PathVariable UUID id, @Valid @RequestBody Decision d) {
        return ApiResponse.ok(service.decide(id, d));
    }
}
