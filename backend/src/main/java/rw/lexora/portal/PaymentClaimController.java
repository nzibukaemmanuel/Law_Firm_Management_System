package rw.lexora.portal;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import rw.lexora.common.api.ApiResponse;
import rw.lexora.portal.PaymentClaimService.*;

/** Payment claims: the client says "I have paid" with a receipt; finance staff accept (recording the payment) or reject. */
@RestController
@RequestMapping("/api/v1")
public class PaymentClaimController {
    public record Reject(String reason) {}

    private final PaymentClaimService service;
    private final PortalService portal;

    public PaymentClaimController(PaymentClaimService service, PortalService portal) {
        this.service = service;
        this.portal = portal;
    }

    @PostMapping(value = "/portal/invoices/{invoiceId}/payment-claims", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('PORTAL_ACCESS')")
    public ApiResponse<Claim> submit(@PathVariable UUID invoiceId, @RequestParam long amount, @RequestParam String method,
                                     @RequestParam(required = false) String reference, @RequestParam LocalDate paidOn,
                                     @RequestPart("receipt") MultipartFile receipt) {
        return ApiResponse.ok(service.submit(portal.currentClientId(), invoiceId, amount, method, reference, paidOn, receipt));
    }

    /** Corrects a payment report the firm turned down and sends it again; the earlier receipt is kept unless a new one is attached. */
    @PostMapping(value = "/portal/payment-claims/{id}/correct", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('PORTAL_ACCESS')")
    public ApiResponse<Claim> correct(@PathVariable UUID id, @RequestParam long amount, @RequestParam String method,
                                      @RequestParam(required = false) String reference, @RequestParam LocalDate paidOn,
                                      @RequestPart(value = "receipt", required = false) MultipartFile receipt) {
        return ApiResponse.ok(service.correct(portal.currentClientId(), id, amount, method, reference, paidOn, receipt));
    }

    @GetMapping("/portal/payment-claims")
    @PreAuthorize("hasAuthority('PORTAL_ACCESS')")
    public ApiResponse<List<Claim>> mine() { return ApiResponse.ok(service.mine(portal.currentClientId())); }

    @GetMapping("/portal/payment-claims/{id}/receipt")
    @PreAuthorize("hasAuthority('PORTAL_ACCESS')")
    public ResponseEntity<InputStreamResource> myReceipt(@PathVariable UUID id) {
        return PortalController.file(service.receiptForClient(portal.currentClientId(), id));
    }

    @GetMapping("/portal-requests/payment-claims")
    @PreAuthorize("hasAuthority('PAYMENT_RECORD')")
    public ApiResponse<List<StaffClaim>> queue(@RequestParam(defaultValue = "true") boolean waitingOnly) {
        return ApiResponse.ok(service.queue(waitingOnly));
    }

    @GetMapping("/portal-requests/payment-claims/{id}/receipt")
    @PreAuthorize("hasAuthority('PAYMENT_RECORD')")
    public ResponseEntity<InputStreamResource> receipt(@PathVariable UUID id) {
        return PortalController.file(service.receiptForStaff(id));
    }

    @PostMapping("/portal-requests/payment-claims/{id}/accept")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('PAYMENT_RECORD')")
    public void accept(@PathVariable UUID id, @RequestBody(required = false) Accept req) {
        service.accept(id, req == null ? new Accept(null, null, null, null) : req);
    }

    @PostMapping("/portal-requests/payment-claims/{id}/reject")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('PAYMENT_RECORD')")
    public void reject(@PathVariable UUID id, @RequestBody Reject req) { service.reject(id, req.reason()); }
}
