package rw.lexora.letters;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class LetterDtos {
    private LetterDtos() {}

    public record Template(UUID id, String name, String description, String body, boolean active, Instant updatedAt) {}

    public record TemplateRequest(@NotBlank @Size(max = 120) String name, @Size(max = 300) String description,
                                  @NotBlank @Size(max = 20000) String body, Boolean active) {}

    public record Placeholder(String key, String label) {}

    public record LetterRequest(@NotNull UUID templateId, @Size(max = 250) String title) {}

    /** The filled-in letter as plain text, shown for checking before it is saved as a document. */
    public record Preview(String title, String text, List<String> missing) {}
}
