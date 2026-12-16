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
import rw.lexora.portal.AppointmentSlotService.*;

/** Client side: see the open times, book one, give a booking back. */
@RestController
@RequestMapping("/api/v1/portal")
@PreAuthorize("hasAuthority('PORTAL_ACCESS')")
public class AppointmentBookingController {
    public record BookRequest(@NotBlank @Size(max = 200) String topic, @Size(max = 1000) String note, UUID matterId) {}

    private final AppointmentSlotService slots;
    private final PortalService portal;

    public AppointmentBookingController(AppointmentSlotService slots, PortalService portal) {
        this.slots = slots;
        this.portal = portal;
    }

    @GetMapping("/slots")
    public ApiResponse<List<OpenSlot>> open() { return ApiResponse.ok(slots.openFor(portal.currentClientId())); }

    @PostMapping("/slots/{id}/book")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Booked> book(@PathVariable UUID id, @Valid @RequestBody BookRequest req) {
        return ApiResponse.ok(slots.book(portal.currentClientId(), CurrentUser.require().id(), id, req.topic(), req.note(), req.matterId()));
    }

    @PostMapping("/appointments/{id}/cancel")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancel(@PathVariable UUID id) { slots.cancelBooking(portal.currentClientId(), id); }
}
