package rw.lexora.calendar;

import jakarta.validation.Valid;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import rw.lexora.calendar.CalendarDtos.*;
import rw.lexora.common.api.ApiResponse;

@RestController
@RequestMapping("/api/v1/calendar/events")
public class CalendarController {
    private final CalendarService service;

    public CalendarController(CalendarService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('CALENDAR_READ')")
    public ApiResponse<List<Event>> list(@RequestParam(required = false) Instant from,
                                         @RequestParam(required = false) Instant to,
                                         @RequestParam(required = false) String type,
                                         @RequestParam(required = false) UUID matterId) {
        return ApiResponse.ok(service.list(from, to, type == null ? null : type.toUpperCase(), matterId));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('CALENDAR_READ')")
    public ApiResponse<Event> get(@PathVariable UUID id) {
        return ApiResponse.ok(service.get(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('CALENDAR_WRITE')")
    public ApiResponse<Event> create(@Valid @RequestBody EventRequest req) {
        return ApiResponse.ok(service.create(req));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('CALENDAR_WRITE')")
    public ApiResponse<Event> update(@PathVariable UUID id, @Valid @RequestBody UpdateRequest req) {
        return ApiResponse.ok(service.update(id, req));
    }

    @PostMapping("/{id}/reschedule")
    @PreAuthorize("hasAuthority('CALENDAR_WRITE')")
    public ApiResponse<Event> reschedule(@PathVariable UUID id, @Valid @RequestBody RescheduleRequest req) {
        return ApiResponse.ok(service.reschedule(id, req));
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAuthority('CALENDAR_WRITE')")
    public ApiResponse<Event> cancel(@PathVariable UUID id, @Valid @RequestBody ReasonRequest req) {
        return ApiResponse.ok(service.cancel(id, req));
    }

    @PostMapping("/{id}/complete")
    @PreAuthorize("hasAuthority('CALENDAR_WRITE')")
    public ApiResponse<Event> complete(@PathVariable UUID id) {
        return ApiResponse.ok(service.complete(id));
    }
}
