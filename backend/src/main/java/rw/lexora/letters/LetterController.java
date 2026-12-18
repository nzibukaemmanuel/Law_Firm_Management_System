package rw.lexora.letters;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import rw.lexora.common.api.ApiResponse;
import rw.lexora.documents.DocumentDtos.DocumentDetail;
import rw.lexora.letters.LetterDtos.*;

@RestController
@RequestMapping("/api/v1")
public class LetterController {
    private final LetterTemplateService templates;
    private final LetterService letters;

    public LetterController(LetterTemplateService templates, LetterService letters) {
        this.templates = templates;
        this.letters = letters;
    }

    /** The templates a person can use to write a letter: only those switched on. */
    @GetMapping("/letter-templates")
    @PreAuthorize("hasAuthority('DOCUMENT_WRITE')")
    public ApiResponse<List<Template>> usable() { return ApiResponse.ok(templates.list(false)); }

    @GetMapping("/letter-templates/placeholders")
    @PreAuthorize("hasAuthority('DOCUMENT_WRITE')")
    public ApiResponse<List<Placeholder>> placeholders() { return ApiResponse.ok(templates.placeholders()); }

    @GetMapping("/letter-templates/manage")
    @PreAuthorize("hasAuthority('SETTINGS_MANAGE')")
    public ApiResponse<List<Template>> all() { return ApiResponse.ok(templates.list(true)); }

    @PostMapping("/letter-templates")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('SETTINGS_MANAGE')")
    public ApiResponse<Template> create(@Valid @RequestBody TemplateRequest req) { return ApiResponse.ok(templates.create(req)); }

    @PutMapping("/letter-templates/{id}")
    @PreAuthorize("hasAuthority('SETTINGS_MANAGE')")
    public ApiResponse<Template> update(@PathVariable UUID id, @Valid @RequestBody TemplateRequest req) { return ApiResponse.ok(templates.update(id, req)); }

    @PostMapping("/matters/{id}/letters/preview")
    @PreAuthorize("hasAuthority('DOCUMENT_WRITE')")
    public ApiResponse<Preview> preview(@PathVariable UUID id, @Valid @RequestBody LetterRequest req) { return ApiResponse.ok(letters.preview(id, req)); }

    @PostMapping("/matters/{id}/letters")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('DOCUMENT_WRITE')")
    public ApiResponse<DocumentDetail> create(@PathVariable UUID id, @Valid @RequestBody LetterRequest req) { return ApiResponse.ok(letters.generate(id, req)); }
}
