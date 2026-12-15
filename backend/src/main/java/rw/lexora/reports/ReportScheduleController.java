package rw.lexora.reports;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import rw.lexora.common.api.ApiResponse;
import rw.lexora.reports.ReportScheduleService.*;

/** Scheduled reports. The service checks the permission of the particular report on every call. */
@RestController
@RequestMapping("/api/v1/reports/schedules")
@PreAuthorize("hasAnyAuthority('REPORT_OPERATIONS','REPORT_FINANCE','REPORT_STAFF')")
public class ReportScheduleController {
    private final ReportScheduleService service;

    public ReportScheduleController(ReportScheduleService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<List<Schedule>> list() { return ApiResponse.ok(service.list()); }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Schedule> create(@Valid @RequestBody ScheduleRequest req) { return ApiResponse.ok(service.create(req)); }

    @PutMapping("/{id}/active")
    public ApiResponse<Schedule> active(@PathVariable UUID id, @Valid @RequestBody ActiveRequest req) { return ApiResponse.ok(service.setActive(id, req.active())); }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable UUID id) {
        service.delete(id);
        return ApiResponse.ok(null);
    }

    @PostMapping("/{id}/run")
    public ApiResponse<GeneratedFile> run(@PathVariable UUID id) { return ApiResponse.ok(service.runNow(id)); }

    @GetMapping("/files")
    public ApiResponse<List<GeneratedFile>> files(@RequestParam(required = false) UUID scheduleId) { return ApiResponse.ok(service.files(scheduleId)); }

    @GetMapping("/files/{id}")
    public ResponseEntity<InputStreamResource> download(@PathVariable UUID id) {
        Download d = service.download(id);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(d.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(d.filename()).build().toString())
                .header("X-Content-Type-Options", "nosniff").body(new InputStreamResource(d.content()));
    }
}
