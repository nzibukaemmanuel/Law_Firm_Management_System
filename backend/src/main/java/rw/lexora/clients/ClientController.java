package rw.lexora.clients;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import rw.lexora.clients.ClientDtos.*;
import rw.lexora.common.api.ApiResponse;
import rw.lexora.common.api.PageResponse;

@RestController
@RequestMapping("/api/v1/clients")
public class ClientController {
    private final ClientService service;

    public ClientController(ClientService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('CLIENT_READ')")
    public ApiResponse<PageResponse<ClientSummary>> search(@RequestParam(required = false) String q,
                                                           @RequestParam(required = false) String type,
                                                           @RequestParam(required = false) String status,
                                                           @RequestParam(defaultValue = "0") int page,
                                                           @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(PageResponse.of(service.search(q, type, status, page, size)));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('CLIENT_READ')")
    public ApiResponse<ClientDetail> get(@PathVariable UUID id) {
        return ApiResponse.ok(service.get(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('CLIENT_WRITE')")
    public ApiResponse<ClientDetail> create(@Valid @RequestBody ClientRequest req,
                                            @RequestParam(defaultValue = "false") boolean confirmDuplicate) {
        return ApiResponse.ok(service.create(req, confirmDuplicate));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('CLIENT_WRITE')")
    public ApiResponse<ClientDetail> update(@PathVariable UUID id, @Valid @RequestBody ClientRequest req,
                                            @RequestParam(defaultValue = "false") boolean confirmDuplicate) {
        return ApiResponse.ok(service.update(id, req, confirmDuplicate));
    }

    @PostMapping("/duplicate-check")
    @PreAuthorize("hasAuthority('CLIENT_WRITE')")
    public ApiResponse<List<DuplicateCandidate>> duplicateCheck(@Valid @RequestBody DuplicateCheckRequest req) {
        return ApiResponse.ok(service.checkDuplicates(req));
    }

    @PostMapping("/{id}/archive")
    @PreAuthorize("hasAuthority('CLIENT_ARCHIVE')")
    public ApiResponse<ClientDetail> archive(@PathVariable UUID id) {
        return ApiResponse.ok(service.archive(id));
    }

    @PostMapping("/{id}/restore")
    @PreAuthorize("hasAuthority('CLIENT_ARCHIVE')")
    public ApiResponse<ClientDetail> restore(@PathVariable UUID id) {
        return ApiResponse.ok(service.restore(id));
    }

    @GetMapping("/{id}/history")
    @PreAuthorize("hasAuthority('CLIENT_READ')")
    public ApiResponse<List<HistoryEntry>> history(@PathVariable UUID id) {
        return ApiResponse.ok(service.history(id));
    }
}