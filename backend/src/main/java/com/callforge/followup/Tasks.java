package com.callforge.followup;

import com.callforge.calling.CallCompleted;
import com.callforge.lead.Leads;
import com.callforge.shared.BadRequestException;
import com.callforge.shared.ForbiddenException;
import com.callforge.shared.NotFoundException;
import com.callforge.workspace.Permission;
import com.callforge.workspace.WorkspaceAccess;
import com.callforge.workspace.Workspaces;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

/** Public API of the follow-up module. */
@Service
@Transactional(readOnly = true)
public class Tasks {

    public record UpcomingTasks(List<TaskView> overdue, List<TaskView> today, List<TaskView> later) {
    }

    private final TaskRepository tasks;
    private final Leads leads;
    private final Workspaces workspaces;
    private final org.springframework.context.ApplicationEventPublisher events;

    Tasks(TaskRepository tasks, Leads leads, Workspaces workspaces, org.springframework.context.ApplicationEventPublisher events) {
        this.events = events;
        this.tasks = tasks;
        this.leads = leads;
        this.workspaces = workspaces;
    }

    /**
     * Runs asynchronously after the call transaction commits. The event stays in the publication
     * registry until this listener succeeds, and the unique source_call_id index makes a
     * redelivery harmless.
     */
    @ApplicationModuleListener
    void on(CallCompleted event) {
        // Any completed call on the lead fulfils the rep's open callbacks for it.
        tasks.openCallbacks(event.workspaceId(), event.leadId(), event.userId()).forEach(Task::complete);
        if (event.callbackAt() != null && !tasks.existsBySourceCallId(event.callId())) {
            String title = event.companyName() == null ? "Callback" : event.companyName();
            tasks.save(new Task(event.workspaceId(), event.leadId(), event.userId(), TaskType.CALLBACK, title,
                    event.callbackAt(), event.callId(), event.userId()));
        }
    }

    /** Open tasks grouped for the "Today" view, in the workspace's time zone. */
    public UpcomingTasks upcoming(WorkspaceAccess access, int days) {
        access.require(Permission.VIEW_DATA);
        ZoneId zone = ZoneId.of(access.timezone());
        Instant now = Instant.now();
        Instant startOfToday = LocalDate.now(zone).atStartOfDay(zone).toInstant();
        Instant startOfTomorrow = LocalDate.now(zone).plusDays(1).atStartOfDay(zone).toInstant();
        Instant horizon = LocalDate.now(zone).plusDays(Math.clamp(days, 1, 60)).atStartOfDay(zone).toInstant();
        List<TaskView> overdue = tasks.openDueBefore(access.workspaceId(), access.userId(), startOfToday).stream()
                .map(t -> toView(t, now)).toList();
        List<TaskView> today = tasks.between(access.workspaceId(), access.userId(), startOfToday, startOfTomorrow)
                .stream().map(t -> toView(t, now)).toList();
        List<TaskView> later = tasks.between(access.workspaceId(), access.userId(), startOfTomorrow, horizon).stream()
                .filter(t -> t.getCompletedAt() == null).map(t -> toView(t, now)).toList();
        return new UpcomingTasks(overdue, today, later);
    }

    public List<TaskView> range(WorkspaceAccess access, Instant from, Instant to) {
        access.require(Permission.VIEW_DATA);
        if (!from.isBefore(to)) throw new BadRequestException("'from' must be before 'to'");
        Instant now = Instant.now();
        return tasks.between(access.workspaceId(), access.userId(), from, to).stream().map(t -> toView(t, now)).toList();
    }

    public List<TaskView> forLead(WorkspaceAccess access, UUID leadId) {
        access.require(Permission.VIEW_DATA);
        Instant now = Instant.now();
        return tasks.forLead(access.workspaceId(), leadId).stream().map(t -> toView(t, now)).toList();
    }

    @Transactional
    public TaskView create(WorkspaceAccess access, UUID leadId, TaskType type, String title, Instant dueAt,
                           UUID assignedTo) {
        access.require(Permission.MANAGE_OWN_LEADS);
        if (leadId != null && !leads.exists(access.workspaceId(), leadId)) throw new NotFoundException("Lead", leadId);
        UUID assignee = resolveAssignee(access, assignedTo);
        Task task = tasks.save(new Task(access.workspaceId(), leadId, assignee, type, title.trim(), dueAt, null,
                access.userId()));
        announceAssignment(access, task);
        return toView(task, Instant.now());
    }

    @Transactional
    public TaskView update(WorkspaceAccess access, UUID id, String title, Instant dueAt, UUID assignedTo,
                           Boolean completed) {
        Task task = tasks.findByIdAndWorkspaceId(id, access.workspaceId())
                .orElseThrow(() -> new NotFoundException("Task", id));
        if (!task.getAssignedTo().equals(access.userId())) access.require(Permission.ASSIGN_LEADS);
        UUID previousAssignee = task.getAssignedTo();
        task.edit(title, dueAt, assignedTo == null ? null : resolveAssignee(access, assignedTo));
        if (!task.getAssignedTo().equals(previousAssignee)) announceAssignment(access, task);
        if (Boolean.TRUE.equals(completed)) task.complete();
        if (Boolean.FALSE.equals(completed)) task.reopen();
        return toView(task, Instant.now());
    }

    private void announceAssignment(WorkspaceAccess access, Task task) {
        if (!task.getAssignedTo().equals(access.userId())) {
            events.publishEvent(new TaskAssigned(access.workspaceId(), task.getId(), task.getAssignedTo(), access.userId(),
                    task.getTitle(), task.getDueAt(), task.getLeadId()));
        }
    }

    private UUID resolveAssignee(WorkspaceAccess access, UUID assignedTo) {
        if (assignedTo == null || assignedTo.equals(access.userId())) return access.userId();
        if (!access.can(Permission.ASSIGN_LEADS)) throw new ForbiddenException("Cannot assign tasks to others");
        if (!workspaces.isMember(access.workspaceId(), assignedTo)) {
            throw new BadRequestException("Assignee is not a workspace member");
        }
        return assignedTo;
    }

    private static TaskView toView(Task t, Instant now) {
        return new TaskView(t.getId(), t.getLeadId(), t.getAssignedTo(), t.getType(), t.getTitle(), t.getDueAt(),
                t.getCompletedAt(), t.getSourceCallId(), t.getCompletedAt() == null && t.getDueAt().isBefore(now));
    }
}
