package rw.lexora.notification;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import rw.lexora.audit.AuditService;
import rw.lexora.common.api.ApiResponse;

/** Lets an administrator see how email is set up and send a test message, so delivery problems show up at once. */
@RestController
@RequestMapping("/api/v1/admin/email")
@PreAuthorize("hasAuthority('SETTINGS_MANAGE')")
public class EmailAdminController {
    public record TestRequest(@NotBlank @Email String to) {}

    public record TestResult(boolean delivered, String detail) {}

    private final MessageSender sender;
    private final EmailOutbox outbox;
    private final AuditService audit;

    public EmailAdminController(MessageSender sender, EmailOutbox outbox, AuditService audit) {
        this.sender = sender;
        this.outbox = outbox;
        this.audit = audit;
    }

    @GetMapping
    public ApiResponse<MessageSender.Status> status() {
        return ApiResponse.ok(sender.status());
    }

    /** Messages that were not delivered at the first try: recipient and subject only, never the text. */
    @GetMapping("/outbox")
    public ApiResponse<java.util.List<EmailOutbox.Item>> outbox() {
        return ApiResponse.ok(outbox.problems());
    }

    /** Removes a failed message from the list once the administrator has dealt with it. */
    @DeleteMapping("/outbox/{id}")
    public ApiResponse<Void> dismiss(@PathVariable java.util.UUID id) {
        if (!outbox.dismiss(id)) throw rw.lexora.common.api.ApiException.notFound("Only a failed message can be removed");
        audit.record("EMAIL_FAILURE_DISMISSED", "SETTINGS", null, Map.of());
        return ApiResponse.ok(null);
    }

    /** Sends one short message now and says whether the mail server accepted it. The address is not stored. */
    @PostMapping("/test")
    public ApiResponse<TestResult> test(@Valid @RequestBody TestRequest req) {
        String failure = sender.sendChecked(req.to().trim(), "LEXORA email test",
                "This is a test message from LEXORA. If you can read it, email delivery works.");
        audit.record("EMAIL_TEST_SENT", "SETTINGS", null, Map.of("delivered", failure == null));
        return ApiResponse.ok(failure == null
                ? new TestResult(true, "The mail server accepted the message. Check the inbox, and the spam folder.")
                : new TestResult(false, failure));
    }
}
