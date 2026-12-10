package rw.lexora.documents;

import jakarta.validation.constraints.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class DocumentDtos {
    private DocumentDtos() {}

    public enum Confidentiality { GENERAL, INTERNAL, CONFIDENTIAL, HIGHLY_CONFIDENTIAL }

    public record CategoryDto(UUID id, String code, String name) {}

    public record PolicyDto(UUID id, String code, String name, int retentionYears, String description) {}

    public record PolicyRequest(@NotBlank @Pattern(regexp = "^[A-Z][A-Z0-9_]{2,39}$") String code,
                                @NotBlank @Size(max = 120) String name, @Min(1) @Max(100) int retentionYears,
                                @Size(max = 500) String description) {}

    public record VersionDto(int versionNo, String filename, String contentType, long sizeBytes, String sha256,
                             String comment, String uploadedBy, Instant uploadedAt) {}

    public record DocumentSummary(UUID id, String title, UUID matterId, String matterReference, UUID clientId,
                                  String category, Confidentiality confidentiality, String status,
                                  int currentVersionNo, String filename, String contentType, long sizeBytes,
                                  boolean sharedWithClient, String uploadedBy, Instant updatedAt) {}

    public record DocumentAccess(boolean canWrite, boolean canManagePermissions, boolean canShare) {}

    public record DocumentDetail(UUID id, String title, String description, UUID matterId, String matterReference,
                                 UUID clientId, CategoryDto category, Confidentiality confidentiality, String status,
                                 int currentVersionNo, boolean sharedWithClient, PolicyDto retentionPolicy,
                                 LocalDate retentionUntil, String createdBy, Instant createdAt, Instant updatedAt,
                                 List<VersionDto> versions, List<UUID> grantedUserIds, DocumentAccess access) {}

    public record UpdateRequest(@NotBlank @Size(max = 250) String title, @Size(max = 1000) String description,
                                UUID categoryId, @NotNull Confidentiality confidentiality, UUID retentionPolicyId) {}

    public record ShareRequest(boolean shared) {}

    public record PermissionsRequest(@NotNull List<UUID> userIds) {}

    public record AccessLogEntry(String action, Integer versionNo, String user, String ipAddress, Instant at) {}
}
