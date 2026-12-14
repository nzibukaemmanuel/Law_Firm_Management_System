package rw.lexora.calendar;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class CalendarDtos {
    private CalendarDtos() {}

    public record EventRequest(
            @NotBlank String eventType,
            @NotBlank @Size(max = 200) String title,
            @Size(max = 2000) String description,
            UUID matterId,
            UUID clientId,
            @NotNull Instant startsAt,
            Instant endsAt,
            @Size(max = 250) String location,
            @Size(max = 200) String court,
            List<UUID> attendeeIds) {}

    public record UpdateRequest(
            @NotBlank @Size(max = 200) String title,
            @Size(max = 2000) String description,
            @Size(max = 250) String location,
            @Size(max = 200) String court,
            List<UUID> attendeeIds) {}

    public record RescheduleRequest(@NotNull Instant startsAt, Instant endsAt, @NotBlank @Size(max = 500) String reason) {}

    public record ReasonRequest(@NotBlank @Size(max = 500) String reason) {}

    public record Attendee(UUID id, String name) {}

    public record Event(UUID id, String eventType, String title, String description, UUID matterId,
                        String matterReference, UUID clientId, Instant startsAt, Instant endsAt, String location,
                        String court, String status, int rescheduleCount, String statusReason,
                        List<Attendee> attendees, boolean canEdit) {}
}
