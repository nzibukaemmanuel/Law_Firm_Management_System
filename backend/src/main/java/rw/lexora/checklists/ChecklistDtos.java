package rw.lexora.checklists;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class ChecklistDtos {
    private ChecklistDtos() {}

    public record Item(@NotBlank @Size(max = 200) String title, @Min(0) @Max(730) Integer dueInDays, String priority) {}

    public record Template(UUID id, String name, String description, boolean active, List<Item> items) {}

    public record TemplateRequest(@NotBlank @Size(max = 120) String name, @Size(max = 300) String description, Boolean active,
                                  @NotNull @Size(min = 1, max = 40) List<@Valid Item> items) {}

    /** assigneeId empty means the lead lawyer of the matter; again confirms applying a checklist that was already applied. */
    public record ApplyRequest(@NotNull UUID templateId, UUID assigneeId, Boolean again) {}

    public record Run(UUID templateId, String templateName, int taskCount, String appliedBy, Instant appliedAt) {}
}
