package rw.lexora.tasks;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class TaskDtos {
    private TaskDtos() {}

    public record TaskRequest(
            @NotBlank @Size(max = 200) String title,
            @Size(max = 2000) String description,
            UUID matterId,
            @NotNull UUID assigneeId,
            String priority,
            LocalDate dueDate) {}

    public record StatusRequest(@NotBlank String status) {}

    public record CommentRequest(@NotBlank @Size(max = 2000) String body) {}

    public record Comment(UUID id, UUID authorId, String authorName, String body, Instant createdAt) {}

    public record Task(UUID id, String title, String description, UUID matterId, String matterReference,
                       UUID assigneeId, String assigneeName, String priority, String status, LocalDate dueDate,
                       boolean overdue, Instant completedAt, UUID createdBy, String createdByName,
                       boolean canEdit, boolean canChangeStatus, Instant createdAt) {}

    public record TaskDetail(Task task, List<Comment> comments) {}
}
