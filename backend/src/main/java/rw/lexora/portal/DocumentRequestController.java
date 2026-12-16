package rw.lexora.portal;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import rw.lexora.common.api.ApiResponse;
import rw.lexora.portal.DocumentRequestService.Item;

/** Staff side: documents the firm has asked this client for. */
@RestController
@RequestMapping("/api/v1/clients/{clientId}/document-requests")
@PreAuthorize("hasAuthority('PORTAL_MANAGE')")
public class DocumentRequestController {
    public record CreateRequest(@NotBlank @Size(max = 150) String title, @Size(max = 500) String description,
                                LocalDate dueDate, UUID matterId) {}

    private final DocumentRequestService service;

    public DocumentRequestController(DocumentRequestService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<List<Item>> list(@PathVariable UUID clientId) { return ApiResponse.ok(service.forClient(clientId)); }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Item> create(@PathVariable UUID clientId, @Valid @RequestBody CreateRequest req) {
        return ApiResponse.ok(service.create(clientId, req.matterId(), req.title(), req.description(), req.dueDate()));
    }

    @PostMapping("/{requestId}/cancel")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancel(@PathVariable UUID clientId, @PathVariable UUID requestId) { service.cancel(clientId, requestId); }
}
