package rw.lexora.portal;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import rw.lexora.common.api.ApiResponse;
import rw.lexora.portal.AppointmentSlotService.*;

/** Staff publish open appointment times. */
@RestController
@RequestMapping("/api/v1/portal-requests/slots")
@PreAuthorize("hasAuthority('PORTAL_MANAGE')")
public class AppointmentSlotController {
    public record PublishRequest(@NotNull LocalDate date, @NotNull LocalTime from, @NotNull LocalTime to,
                                 @Min(15) @Max(90) int minutes, @Size(max = 250) String location) {}

    public record CancelRequest(@Size(max = 500) String reason) {}

    private final AppointmentSlotService service;

    public AppointmentSlotController(AppointmentSlotService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<List<Slot>> list(@RequestParam(defaultValue = "true") boolean mine) { return ApiResponse.ok(service.upcoming(mine)); }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<List<Slot>> publish(@Valid @RequestBody PublishRequest req) {
        return ApiResponse.ok(service.publish(req.date(), req.from(), req.to(), req.minutes(), req.location()));
    }

    @PostMapping("/{id}/cancel")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancel(@PathVariable UUID id, @RequestBody(required = false) CancelRequest req) {
        service.cancel(id, req == null ? null : req.reason());
    }
}
