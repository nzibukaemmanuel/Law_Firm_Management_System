package rw.lexora.portal;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import rw.lexora.documents.DocumentDtos.Confidentiality;

/** Documents and appointment requests that clients send, and the staff decisions on them. */
public final class PortalRequestDtos {
    private PortalRequestDtos() {}

    public record UploadItem(UUID id, UUID clientId, String clientName, UUID matterId, String matterReference,
                             String filename, long sizeBytes, String note, String status, String reviewNote,
                             UUID documentId, Instant createdAt) {}

    public record AcceptUpload(@Size(max = 250) String title, UUID matterId, UUID categoryId,
                               Confidentiality confidentiality, Boolean sharedWithClient) {}

    public record RejectRequest(@NotBlank @Size(max = 500) String reason) {}

    public record AppointmentRequest(@NotNull Instant preferredStart, @Min(15) @Max(240) int durationMinutes,
                                     @NotBlank @Size(max = 200) String topic, @Size(max = 1000) String note,
                                     UUID matterId) {}

    public record AppointmentItem(UUID id, UUID clientId, String clientName, UUID matterId, String matterReference,
                                  Instant preferredStart, int durationMinutes, String topic, String note, String status,
                                  String responseNote, UUID eventId, Instant createdAt) {}

    public record ConfirmAppointment(Instant startsAt, @Min(15) @Max(240) Integer durationMinutes,
                                     @Size(max = 250) String location, @Size(max = 500) String responseNote,
                                     List<UUID> attendeeIds) {}

    public record DeclineAppointment(@NotBlank @Size(max = 500) String reason) {}
}
