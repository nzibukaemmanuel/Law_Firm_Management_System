package rw.lexora.trust;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import rw.lexora.common.api.ApiResponse;
import rw.lexora.trust.TrustService.*;

@RestController
@RequestMapping("/api/v1/trust")
public class TrustController {
    private final TrustService service;

    public TrustController(TrustService service) {
        this.service = service;
    }

    @GetMapping("/summary")
    @PreAuthorize("hasAuthority('TRUST_READ')")
    public ApiResponse<Summary> summary() { return ApiResponse.ok(service.summary()); }

    @GetMapping("/accounts")
    @PreAuthorize("hasAuthority('TRUST_READ')")
    public ApiResponse<List<Account>> accounts() { return ApiResponse.ok(service.accounts()); }

    @GetMapping("/accounts/{clientId}/entries")
    @PreAuthorize("hasAuthority('TRUST_READ')")
    public ApiResponse<List<Entry>> entries(@PathVariable UUID clientId) { return ApiResponse.ok(service.entries(clientId)); }

    @GetMapping("/accounts/{clientId}/open-invoices")
    @PreAuthorize("hasAuthority('TRUST_READ')")
    public ApiResponse<List<OpenInvoice>> openInvoices(@PathVariable UUID clientId) { return ApiResponse.ok(service.openInvoices(clientId)); }

    @PostMapping("/deposits")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('TRUST_WRITE')")
    public ApiResponse<Entry> deposit(@Valid @RequestBody DepositRequest req) { return ApiResponse.ok(service.deposit(req)); }

    @PostMapping("/withdrawals")
    @PreAuthorize("hasAuthority('TRUST_WRITE')")
    public ResponseEntity<ApiResponse<Result>> withdraw(@Valid @RequestBody WithdrawalRequest req) { return reply(service.withdraw(req)); }

    @PostMapping("/invoice-payments")
    @PreAuthorize("hasAuthority('TRUST_WRITE')")
    public ResponseEntity<ApiResponse<Result>> payInvoice(@Valid @RequestBody InvoiceTransferRequest req) { return reply(service.payInvoice(req)); }

    @PostMapping("/entries/{id}/reverse")
    @PreAuthorize("hasAuthority('TRUST_WRITE')")
    public ResponseEntity<ApiResponse<Result>> reverse(@PathVariable UUID id, @Valid @RequestBody ReverseRequest req) {
        return reply(service.reverse(id, req));
    }

    @GetMapping("/reconciliations")
    @PreAuthorize("hasAuthority('TRUST_READ')")
    public ApiResponse<List<Reconciliation>> reconciliations() { return ApiResponse.ok(service.reconciliations()); }

    @PostMapping("/reconciliations")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('TRUST_RECONCILE')")
    public ApiResponse<Reconciliation> reconcile(@Valid @RequestBody ReconciliationRequest req) { return ApiResponse.ok(service.reconcile(req)); }

    /** 200 when the entry was recorded; 202 when it now waits for a second person to approve it. */
    private static ResponseEntity<ApiResponse<Result>> reply(Result r) {
        return ResponseEntity.status(r.approval() == null ? HttpStatus.OK : HttpStatus.ACCEPTED).body(ApiResponse.ok(r));
    }
}
