package rw.lexora.portal;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import rw.lexora.common.api.ApiResponse;
import rw.lexora.portal.PortalRequestDtos.*;

/** Staff side: review what clients sent. Needs PORTAL_MANAGE; matter-level access rules still apply. */
@RestController
@RequestMapping("/api/v1/portal-requests")
@PreAuthorize("hasAuthority('PORTAL_MANAGE')")
public class PortalQueueController {
    private final PortalRequestsService service;

    public PortalQueueController(PortalRequestsService service) {
        this.service = service;
    }

    @GetMapping("/uploads")
    public ApiResponse<List<UploadItem>> uploads(@RequestParam(required = false) String status) {
        return ApiResponse.ok(service.queueUploads(status));
    }

    @PostMapping("/uploads/{id}/accept")
    public ApiResponse<UploadItem> accept(@PathVariable UUID id, @Valid @RequestBody AcceptUpload req) {
        return ApiResponse.ok(service.acceptUpload(id, req));
    }

    @PostMapping("/uploads/{id}/reject")
    public ApiResponse<UploadItem> reject(@PathVariable UUID id, @Valid @RequestBody RejectRequest req) {
        return ApiResponse.ok(service.rejectUpload(id, req));
    }

    @GetMapping("/appointments")
    public ApiResponse<List<AppointmentItem>> appointments(@RequestParam(required = false) String status) {
        return ApiResponse.ok(service.queueAppointments(status));
    }

    @PostMapping("/appointments/{id}/confirm")
    public ApiResponse<AppointmentItem> confirm(@PathVariable UUID id, @Valid @RequestBody ConfirmAppointment req) {
        return ApiResponse.ok(service.confirm(id, req));
    }

    @PostMapping("/appointments/{id}/decline")
    public ApiResponse<AppointmentItem> decline(@PathVariable UUID id, @Valid @RequestBody DeclineAppointment req) {
        return ApiResponse.ok(service.decline(id, req));
    }
}
