package rw.lexora.portal;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import rw.lexora.common.api.ApiResponse;
import rw.lexora.portal.PortalDtos.*;

/** Staff endpoints for a client's portal accounts, messages and communication log. */
@RestController
@RequestMapping("/api/v1/clients/{clientId}")
public class ClientCommsController {
    private final ClientCommsService service;

    public ClientCommsController(ClientCommsService service) {
        this.service = service;
    }

    @GetMapping("/portal-users")
    @PreAuthorize("hasAuthority('PORTAL_MANAGE')")
    public ApiResponse<List<PortalUser>> portalUsers(@PathVariable UUID clientId) { return ApiResponse.ok(service.portalUsers(clientId)); }

    @PostMapping("/portal-users")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('PORTAL_MANAGE')")
    public ApiResponse<PortalUser> invite(@PathVariable UUID clientId, @Valid @RequestBody InviteRequest req) {
        return ApiResponse.ok(service.invite(clientId, req));
    }

    @PostMapping("/portal-users/{userId}/invite")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @PreAuthorize("hasAuthority('PORTAL_MANAGE')")
    public void resendInvite(@PathVariable UUID clientId, @PathVariable UUID userId) {
        service.resendInvite(clientId, userId);
    }

    @DeleteMapping("/portal-users/{userId}")
    @PreAuthorize("hasAuthority('PORTAL_MANAGE')")
    public ApiResponse<Void> revoke(@PathVariable UUID clientId, @PathVariable UUID userId,
                                    @RequestParam(defaultValue = "false") boolean permanent) {
        if (permanent) service.remove(clientId, userId); else service.revoke(clientId, userId);
        return ApiResponse.ok(null);
    }

    @GetMapping("/messages")
    @PreAuthorize("hasAuthority('CLIENT_READ')")
    public ApiResponse<List<Message>> messages(@PathVariable UUID clientId) {
        List<Message> list = service.messages(clientId);
        service.markRead(clientId);
        return ApiResponse.ok(list);
    }

    @PostMapping("/messages")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('COMMUNICATION_SEND')")
    public ApiResponse<Message> send(@PathVariable UUID clientId, @Valid @RequestBody MessageRequest req) {
        return ApiResponse.ok(service.send(clientId, req));
    }

    @PostMapping("/messages/{messageId}/delete")
    @PreAuthorize("hasAuthority('MESSAGE_DELETE')")
    public ApiResponse<Void> deleteMessage(@PathVariable UUID clientId, @PathVariable UUID messageId,
                                           @Valid @RequestBody DeleteMessageRequest req) {
        service.deleteMessage(clientId, messageId, req.reason());
        return ApiResponse.ok(null);
    }

    @GetMapping("/communications")
    @PreAuthorize("hasAuthority('CLIENT_READ')")
    public ApiResponse<List<Communication>> communications(@PathVariable UUID clientId) {
        return ApiResponse.ok(service.communications(clientId));
    }

    @PostMapping("/communications")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('COMMUNICATION_SEND')")
    public ApiResponse<Communication> log(@PathVariable UUID clientId, @Valid @RequestBody CommunicationRequest req) {
        return ApiResponse.ok(service.log(clientId, req));
    }
}
