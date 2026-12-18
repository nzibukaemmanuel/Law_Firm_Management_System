package rw.lexora.matters;

import jakarta.validation.constraints.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class MatterDtos {
    private MatterDtos() {}

    public record CategoryDto(UUID id, String code, String name) {}

    public record DepartmentDto(UUID id, String code, String name) {}

    public record LawyerRef(UUID userId, String fullName, AssignmentRole role) {}

    public record LawyerOption(UUID id, String fullName, String email, boolean canLead) {}

    public record PartyRequest(@NotNull PartyType type, @NotBlank @Size(max = 200) String name,
                               @Size(max = 500) String description, @Email @Size(max = 254) String email,
                               @Pattern(regexp = "^[+0-9 ()\\-]{7,30}$", message = "Phone number is not valid") String phone) {}

    public record PartyDto(UUID id, PartyType type, String name, String description, String email, String phone) {
        static PartyDto from(MatterParty p) {
            return new PartyDto(p.getId(), p.getType(), p.getName(), p.getDescription(), p.getEmail(), p.getPhone());
        }
    }

    public record MatterRequest(@NotBlank @Size(max = 250) String title, @Size(max = 10000) String description,
                                @NotNull UUID categoryId, @NotNull UUID clientId, MatterPriority priority,
                                UUID departmentId, @Size(max = 200) String court, @Size(max = 200) String jurisdiction,
                                @Size(max = 80) String caseNumber, UUID leadUserId, List<UUID> supportingUserIds,
                                UUID conflictCheckId, @Size(max = 1000) String conflictOverrideReason) {}

    public record UpdateMatterRequest(@NotBlank @Size(max = 250) String title, @Size(max = 10000) String description,
                                      @NotNull UUID categoryId, @NotNull MatterPriority priority, UUID departmentId,
                                      @Size(max = 200) String court, @Size(max = 200) String jurisdiction,
                                      @Size(max = 80) String caseNumber) {}

    /** Optional list filters; null or blank means "no filter". */
    public record MatterSearchCriteria(String q, String status, String category, String priority, String client,
                                       String lead) {}

    public record StatusChangeRequest(@NotNull MatterStatus status, @Size(max = 500) String reason, Boolean acknowledgeOpenItems) {}

    /** moveOpenTasks: open tasks of lawyers who leave the matter move to the new lead. */
    public record LawyersRequest(@NotNull UUID leadUserId, List<UUID> supportingUserIds, Boolean moveOpenTasks) {}

    /**
     * Hand many matters to a new lead. Give either the matters, or the lawyer whose open matters are all handed over.
     * keepPreviousLead: the old lead stays on as a supporting lawyer. Supporting lawyers are kept.
     */
    public record BulkReassignRequest(List<UUID> matterIds, UUID fromUserId, @NotNull UUID newLeadUserId,
                                      Boolean keepPreviousLead, Boolean moveOpenTasks) {}

    public record BulkReassignItem(UUID matterId, String reference, boolean done, String message) {}

    public record BulkReassignResult(int requested, int done, int failed, List<BulkReassignItem> items) {}

    public record EventRequest(@NotNull EventType type, @NotBlank @Size(max = 250) String title,
                               @Size(max = 10000) String body, LocalDate eventDate, Boolean privileged) {}

    public record MatterSummary(UUID id, String reference, String title, MatterStatus status, MatterPriority priority,
                                CategoryDto category, UUID clientId, String clientName, String clientReference,
                                String leadLawyer, String court, LocalDate openedOn, Instant updatedAt) {}

    public record ConflictRef(UUID id, String reference, String decision) {}

    public record AccessFlags(boolean canWrite, boolean canAssign, boolean canViewPrivileged) {}

    public record MatterDetail(UUID id, String reference, String title, String description, MatterStatus status,
                               MatterPriority priority, CategoryDto category, UUID clientId, String clientName,
                               String clientReference, DepartmentDto department, String court, String jurisdiction,
                               String caseNumber, LocalDate openedOn, LocalDate closedOn, String closureReason,
                               List<PartyDto> parties, List<LawyerRef> lawyers, ConflictRef conflictCheck,
                               AccessFlags access, Instant createdAt, Instant updatedAt) {}

    public record TimelineEntry(String kind, UUID id, Instant at, LocalDate date, String type, String title,
                                String body, boolean privileged, String actor) {}

    public record NameRequest(@NotBlank @Pattern(regexp = "^[A-Z][A-Z0-9_]{2,39}$",
            message = "Use 3-40 upper-case letters, digits or underscores") String code,
                              @NotBlank @Size(max = 120) String name) {}

    public record ActivityEntry(String action, String actorEmail, Instant occurredAt, String details) {}
}
