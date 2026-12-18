package rw.lexora.calendar;

import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import rw.lexora.common.api.ApiResponse;
import rw.lexora.identity.security.CurrentUser;

@RestController
@RequestMapping("/api/v1")
public class CalendarFeedController {
    private final CalendarFeedService service;

    public CalendarFeedController(CalendarFeedService service) { this.service = service; }

    @GetMapping("/calendar-feed")
    public ApiResponse<CalendarFeedService.Status> status() { return ApiResponse.ok(service.status(CurrentUser.require().id())); }

    /** Returns the new secret once. The link is /api/v1/calendar-feed/{token}/lexora.ics. */
    @PostMapping("/calendar-feed")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Map<String, String>> create() { return ApiResponse.ok(Map.of("token", service.create(CurrentUser.require().id()))); }

    @DeleteMapping("/calendar-feed")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revoke() { service.revoke(CurrentUser.require().id()); }

    /** Open to the calendar app: the secret in the link is the key. */
    @GetMapping("/calendar-feed/{token}/lexora.ics")
    public ResponseEntity<byte[]> feed(@PathVariable String token) {
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "private, no-store").header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.parseMediaType("text/calendar; charset=utf-8")).body(service.feed(token));
    }
}
