package rw.lexora.leave;

import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import rw.lexora.common.api.ApiResponse;
import rw.lexora.leave.LeaveService.*;

@RestController
@RequestMapping("/api/v1/leave")
public class LeaveController {
    private final LeaveService service;

    public LeaveController(LeaveService service) {
        this.service = service;
    }

    @GetMapping("/types")
    @PreAuthorize("hasAuthority('LEAVE_REQUEST')")
    public ApiResponse<List<LeaveType>> types() { return ApiResponse.ok(service.types()); }

    @PutMapping("/types/{code}")
    @PreAuthorize("hasAuthority('SETTINGS_MANAGE')")
    public ApiResponse<LeaveType> updateType(@PathVariable String code, @Valid @RequestBody TypeUpdate req) {
        return ApiResponse.ok(service.updateType(code, req));
    }

    @GetMapping("/holidays")
    @PreAuthorize("hasAuthority('LEAVE_REQUEST')")
    public ApiResponse<List<Holiday>> holidays(@RequestParam(required = false) Integer year) {
        return ApiResponse.ok(service.holidays(year == null ? LocalDate.now().getYear() : year));
    }

    @PostMapping("/holidays")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('SETTINGS_MANAGE')")
    public ApiResponse<Holiday> addHoliday(@Valid @RequestBody HolidayRequest req) { return ApiResponse.ok(service.addHoliday(req)); }

    @DeleteMapping("/holidays/{date}")
    @PreAuthorize("hasAuthority('SETTINGS_MANAGE')")
    public ApiResponse<Void> removeHoliday(@PathVariable LocalDate date) {
        service.removeHoliday(date);
        return ApiResponse.ok(null);
    }

    @GetMapping("/balance")
    @PreAuthorize("hasAuthority('LEAVE_REQUEST')")
    public ApiResponse<List<Balance>> balance(@RequestParam(required = false) Integer year) {
        return ApiResponse.ok(service.balance(year == null ? LocalDate.now().getYear() : year));
    }

    @GetMapping("/requests/mine")
    @PreAuthorize("hasAuthority('LEAVE_REQUEST')")
    public ApiResponse<List<LeaveRequest>> mine() { return ApiResponse.ok(service.mine()); }

    @PostMapping("/requests")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('LEAVE_REQUEST')")
    public ApiResponse<LeaveRequest> create(@Valid @RequestBody CreateRequest req) { return ApiResponse.ok(service.create(req)); }

    @PostMapping("/requests/{id}/cancel")
    @PreAuthorize("hasAuthority('LEAVE_REQUEST')")
    public ApiResponse<LeaveRequest> cancel(@PathVariable UUID id) { return ApiResponse.ok(service.cancel(id)); }

    @GetMapping("/requests")
    @PreAuthorize("hasAuthority('LEAVE_APPROVE')")
    public ApiResponse<List<LeaveRequest>> all(@RequestParam(required = false) String status) {
        return ApiResponse.ok(service.all(status));
    }

    @PostMapping("/requests/{id}/approve")
    @PreAuthorize("hasAuthority('LEAVE_APPROVE')")
    public ApiResponse<LeaveRequest> approve(@PathVariable UUID id, @Valid @RequestBody(required = false) Decision d) {
        return ApiResponse.ok(service.decide(id, true, d == null ? null : d.note()));
    }

    @PostMapping("/requests/{id}/reject")
    @PreAuthorize("hasAuthority('LEAVE_APPROVE')")
    public ApiResponse<LeaveRequest> reject(@PathVariable UUID id, @Valid @RequestBody(required = false) Decision d) {
        return ApiResponse.ok(service.decide(id, false, d == null ? null : d.note()));
    }
}
