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
import rw.lexora.portal.ClientUpdateService.Update;

/** Staff side: what the client is told about a matter. */
@RestController
@RequestMapping("/api/v1/matters/{matterId}/client-updates")
public class ClientUpdateController {
    public record UpdateRequest(@NotBlank @Size(max = 150) String title, @Size(max = 1000) String body) {}

    public record NextStepRequest(@Size(max = 300) String text, java.time.LocalDate on) {}

    private final ClientUpdateService service;

    public ClientUpdateController(ClientUpdateService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAnyAuthority('MATTER_READ','MATTER_READ_ALL')")
    public ApiResponse<List<Update>> list(@PathVariable UUID matterId) {
        return ApiResponse.ok(service.list(matterId));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('MATTER_WRITE')")
    public ApiResponse<Update> publish(@PathVariable UUID matterId, @Valid @RequestBody UpdateRequest req) {
        return ApiResponse.ok(service.publish(matterId, req.title(), req.body()));
    }

    @GetMapping("/next-step")
    @PreAuthorize("hasAnyAuthority('MATTER_READ','MATTER_READ_ALL')")
    public ApiResponse<ClientUpdateService.NextStep> nextStep(@PathVariable UUID matterId) {
        return ApiResponse.ok(service.nextStep(matterId));
    }

    @PutMapping("/next-step")
    @PreAuthorize("hasAuthority('MATTER_WRITE')")
    public ApiResponse<ClientUpdateService.NextStep> setNextStep(@PathVariable UUID matterId, @Valid @RequestBody NextStepRequest req) {
        return ApiResponse.ok(service.setNextStep(matterId, req.text(), req.on()));
    }

    @PostMapping("/{updateId}/retract")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('MATTER_WRITE')")
    public void retract(@PathVariable UUID matterId, @PathVariable UUID updateId) {
        service.retract(matterId, updateId);
    }
}
