package rw.lexora.portal;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import rw.lexora.common.api.ApiResponse;
import rw.lexora.portal.PortalRequestDtos.*;

/** Client side: send a document, ask for an appointment, see the answers. */
@RestController
@RequestMapping("/api/v1/portal")
@PreAuthorize("hasAuthority('PORTAL_ACCESS')")
public class PortalRequestsController {
    private final PortalRequestsService service;

    public PortalRequestsController(PortalRequestsService service) {
        this.service = service;
    }

    @PostMapping(path = "/uploads", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<UploadItem> upload(@RequestPart("file") MultipartFile file,
                                          @RequestParam(required = false) UUID matterId,
                                          @RequestParam(required = false) String note,
                                          @RequestParam(required = false) UUID requestId) {
        return ApiResponse.ok(service.upload(file, matterId, note, requestId));
    }

    @GetMapping("/uploads")
    public ApiResponse<List<UploadItem>> uploads() { return ApiResponse.ok(service.myUploads()); }

    @PostMapping("/appointments")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<AppointmentItem> request(@Valid @RequestBody AppointmentRequest req) {
        return ApiResponse.ok(service.request(req));
    }

    @GetMapping("/appointments")
    public ApiResponse<List<AppointmentItem>> appointments() { return ApiResponse.ok(service.myAppointments()); }
}
