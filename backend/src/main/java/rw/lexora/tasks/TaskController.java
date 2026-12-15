package rw.lexora.tasks;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import rw.lexora.common.api.ApiResponse;
import rw.lexora.common.api.PageResponse;
import rw.lexora.tasks.TaskDtos.*;

@RestController
@RequestMapping("/api/v1/tasks")
public class TaskController {
    private final TaskService service;

    public TaskController(TaskService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('TASK_READ')")
    public ApiResponse<List<Task>> list(@RequestParam(defaultValue = "mine") String scope,
                                        @RequestParam(required = false) String status,
                                        @RequestParam(required = false) UUID matterId,
                                        @RequestParam(defaultValue = "false") boolean overdue,
                                        @RequestParam(required = false) String priority,
                                        @RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate dueFrom,
                                        @RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate dueTo) {
        return ApiResponse.ok(service.list(scope, status == null ? null : status.toUpperCase(), matterId, overdue,
                priority == null || priority.isBlank() ? null : priority.toUpperCase(), dueFrom, dueTo));
    }

    /** Same filters as the list, plus a search box and real paging (page is 0-based, size 1 to 100). */
    @GetMapping("/page")
    @PreAuthorize("hasAuthority('TASK_READ')")
    public ApiResponse<PageResponse<Task>> page(@RequestParam(defaultValue = "mine") String scope,
                                                @RequestParam(required = false) String status,
                                                @RequestParam(required = false) UUID matterId,
                                                @RequestParam(defaultValue = "false") boolean overdue,
                                                @RequestParam(required = false) String priority,
                                                @RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate dueFrom,
                                                @RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate dueTo,
                                                @RequestParam(required = false) String q,
                                                @RequestParam(defaultValue = "0") int page,
                                                @RequestParam(defaultValue = "10") int size) {
        return ApiResponse.ok(service.page(scope, status == null ? null : status.toUpperCase(), matterId, overdue,
                priority == null || priority.isBlank() ? null : priority.toUpperCase(), dueFrom, dueTo, q, page, size));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('TASK_READ')")
    public ApiResponse<TaskDetail> get(@PathVariable UUID id) {
        return ApiResponse.ok(service.get(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('TASK_WRITE')")
    public ApiResponse<Task> create(@Valid @RequestBody TaskRequest req) {
        return ApiResponse.ok(service.create(req));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('TASK_WRITE')")
    public ApiResponse<Task> update(@PathVariable UUID id, @Valid @RequestBody TaskRequest req) {
        return ApiResponse.ok(service.update(id, req));
    }

    @PostMapping("/{id}/status")
    @PreAuthorize("hasAuthority('TASK_READ')")
    public ApiResponse<Task> status(@PathVariable UUID id, @Valid @RequestBody StatusRequest req) {
        return ApiResponse.ok(service.changeStatus(id, req));
    }

    @PostMapping("/{id}/comments")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('TASK_READ')")
    public ApiResponse<Comment> comment(@PathVariable UUID id, @Valid @RequestBody CommentRequest req) {
        return ApiResponse.ok(service.comment(id, req));
    }
}
