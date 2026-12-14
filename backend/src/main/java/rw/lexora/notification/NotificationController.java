package rw.lexora.notification;

import java.util.UUID;
import org.springframework.web.bind.annotation.*;
import rw.lexora.common.api.ApiResponse;
import rw.lexora.notification.NotificationService.Inbox;

/** The caller's own notifications; there is no way to read someone else's. */
@RestController
@RequestMapping("/api/v1/notifications")
public class NotificationController {
    private final NotificationService service;

    public NotificationController(NotificationService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<Inbox> inbox(@RequestParam(defaultValue = "false") boolean unreadOnly) {
        return ApiResponse.ok(service.inbox(unreadOnly));
    }

    @PostMapping("/{id}/read")
    public ApiResponse<Void> read(@PathVariable UUID id) {
        service.markRead(id);
        return ApiResponse.ok(null);
    }

    @PostMapping("/read-all")
    public ApiResponse<Void> readAll() {
        service.markAllRead();
        return ApiResponse.ok(null);
    }
}
