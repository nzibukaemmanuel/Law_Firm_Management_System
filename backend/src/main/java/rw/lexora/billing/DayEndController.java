package rw.lexora.billing;

import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import rw.lexora.billing.DayEndService.*;
import rw.lexora.common.api.ApiResponse;
import rw.lexora.matters.MatterService;

/** End-of-day reconciliation of payments. */
@RestController
@RequestMapping("/api/v1/billing/day-end")
public class DayEndController {
    private final DayEndService service;

    public DayEndController(DayEndService service) {
        this.service = service;
    }

    /** What the system says was received on a day (today when no date is given), and whether it was closed. */
    @GetMapping
    @PreAuthorize("hasAuthority('BILLING_READ')")
    public ApiResponse<Day> day(@RequestParam(required = false) LocalDate date) {
        return ApiResponse.ok(service.day(date == null ? LocalDate.now(MatterService.FIRM_ZONE) : date));
    }

    @GetMapping("/recent")
    @PreAuthorize("hasAuthority('BILLING_READ')")
    public ApiResponse<List<Recent>> recent() { return ApiResponse.ok(service.recent()); }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('PAYMENT_RECORD')")
    public ApiResponse<Day> close(@Valid @RequestBody CloseRequest req) { return ApiResponse.ok(service.close(req)); }
}
