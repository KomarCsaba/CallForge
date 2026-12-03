package com.callforge.followup;

import org.jspecify.annotations.Nullable;

import com.callforge.workspace.WorkspaceAccess;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Tag(name = "Follow-ups")
@RestController
@RequestMapping("/api/v1")
class TaskController {

    private final Tasks tasks;

    TaskController(Tasks tasks) {
        this.tasks = tasks;
    }

    @GetMapping("/tasks/upcoming")
    Tasks.UpcomingTasks upcoming(WorkspaceAccess access, @RequestParam(defaultValue = "7") int days) {
        return tasks.upcoming(access, days);
    }

    @GetMapping("/tasks")
    List<TaskView> range(WorkspaceAccess access, @RequestParam Instant from, @RequestParam Instant to) {
        return tasks.range(access, from, to);
    }

    @GetMapping("/leads/{leadId}/tasks")
    List<TaskView> forLead(WorkspaceAccess access, @PathVariable UUID leadId) {
        return tasks.forLead(access, leadId);
    }

    record CreateTaskRequest(@Nullable UUID leadId, @NotNull TaskType type, @NotBlank @Size(max = 300) String title,
                             @NotNull Instant dueAt, @Nullable UUID assignedTo) {
    }

    @PostMapping("/tasks")
    @ResponseStatus(HttpStatus.CREATED)
    TaskView create(WorkspaceAccess access, @Valid @RequestBody CreateTaskRequest body) {
        return tasks.create(access, body.leadId(), body.type(), body.title(), body.dueAt(), body.assignedTo());
    }

    record UpdateTaskRequest(@Size(max = 300) @Nullable String title, @Nullable Instant dueAt, @Nullable UUID assignedTo, @Nullable Boolean completed) {
    }

    @PatchMapping("/tasks/{id}")
    TaskView update(WorkspaceAccess access, @PathVariable UUID id, @Valid @RequestBody UpdateTaskRequest body) {
        return tasks.update(access, id, body.title(), body.dueAt(), body.assignedTo(), body.completed());
    }
}
