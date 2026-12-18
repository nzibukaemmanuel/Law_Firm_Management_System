package rw.lexora.checklists;

import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import rw.lexora.checklists.ChecklistDtos.*;
import rw.lexora.common.api.ApiResponse;

@RestController
@RequestMapping("/api/v1")
public class ChecklistController {
    private final ChecklistService service;

    public ChecklistController(ChecklistService service) { this.service = service; }

    /** Checklists a person can apply: only those switched on. */
    @GetMapping("/checklists")
    @PreAuthorize("hasAuthority('TASK_WRITE')")
    public ApiResponse<List<Template>> usable() { return ApiResponse.ok(service.list(false)); }

    @GetMapping("/checklists/manage")
    @PreAuthorize("hasAuthority('SETTINGS_MANAGE')")
    public ApiResponse<List<Template>> all() { return ApiResponse.ok(service.list(true)); }

    @PostMapping("/checklists")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('SETTINGS_MANAGE')")
    public ApiResponse<Template> create(@Valid @RequestBody TemplateRequest req) { return ApiResponse.ok(service.create(req)); }

    @PutMapping("/checklists/{id}")
    @PreAuthorize("hasAuthority('SETTINGS_MANAGE')")
    public ApiResponse<Template> update(@PathVariable UUID id, @Valid @RequestBody TemplateRequest req) { return ApiResponse.ok(service.update(id, req)); }

    @GetMapping("/matters/{id}/checklists")
    @PreAuthorize("hasAuthority('TASK_WRITE')")
    public ApiResponse<List<Run>> runs(@PathVariable UUID id) { return ApiResponse.ok(service.runs(id)); }

    @PostMapping("/matters/{id}/checklists")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('TASK_WRITE')")
    public ApiResponse<Map<String, Integer>> apply(@PathVariable UUID id, @Valid @RequestBody ApplyRequest req) {
        return ApiResponse.ok(Map.of("tasks", service.apply(id, req)));
    }
}
