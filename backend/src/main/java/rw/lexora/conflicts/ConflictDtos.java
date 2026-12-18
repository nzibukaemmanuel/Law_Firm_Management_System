package rw.lexora.conflicts;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class ConflictDtos {
    private ConflictDtos() {}

    public enum SubjectRole { PROSPECTIVE_CLIENT, OPPOSING_PARTY, RELATED_ORGANIZATION, OTHER }

    public enum Decision { NO_CONFLICT, CONFLICT_EXISTS, NEEDS_ESCALATION }

    public record SubjectRequest(@NotBlank @Size(max = 200) String name, @NotNull SubjectRole role,
                                 @Size(max = 40) String identifier) {}

    public record CheckRequest(@Size(max = 300) String purpose, UUID clientId,
                               @NotEmpty @Size(max = 10) List<@Valid SubjectRequest> subjects) {}

    public record ReviewRequest(@NotNull Decision decision, @Size(max = 2000) String notes) {}

    public record MatchDto(UUID id, UUID subjectId, String subjectName, String entityType, UUID entityId,
                           String matchedName, String matchedField, String clientReference, String matterReference,
                           double score) {}

    /** One possible match from a quick look-up; nothing is recorded. */
    public record QuickMatch(String entityType, String matchedName, String clientReference, String matterReference, double score) {}

    public record SubjectDto(UUID id, String name, SubjectRole role, String identifier) {}

    public record CheckSummary(UUID id, String reference, String purpose, String status, String decision,
                               String requestedBy, int matchCount, Instant createdAt) {}

    public record CheckDetail(UUID id, String reference, String purpose, String status, Decision decision,
                              String requestedBy, String reviewedBy, Instant reviewedAt, String reviewNotes,
                              List<SubjectDto> subjects, List<MatchDto> matches, Instant createdAt) {}
}
