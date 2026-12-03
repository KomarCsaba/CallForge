package com.callforge.followup;

import com.callforge.shared.AbstractEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "tasks")
class Task extends AbstractEntity {

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "lead_id")
    private UUID leadId;

    @Column(name = "assigned_to", nullable = false)
    private UUID assignedTo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TaskType type;

    @Column(nullable = false)
    private String title;

    @Column(name = "due_at", nullable = false)
    private Instant dueAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "source_call_id", updatable = false)
    private UUID sourceCallId;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private long version;

    protected Task() {
    }

    Task(UUID workspaceId, UUID leadId, UUID assignedTo, TaskType type, String title, Instant dueAt,
         UUID sourceCallId, UUID createdBy) {
        this.workspaceId = workspaceId;
        this.leadId = leadId;
        this.assignedTo = assignedTo;
        this.type = type;
        this.title = title;
        this.dueAt = dueAt;
        this.sourceCallId = sourceCallId;
        this.createdBy = createdBy;
        this.createdAt = Instant.now();
        this.updatedAt = createdAt;
    }

    void complete() {
        if (completedAt == null) completedAt = Instant.now();
        updatedAt = Instant.now();
    }

    void reopen() {
        completedAt = null;
        updatedAt = Instant.now();
    }

    void edit(String title, Instant dueAt, UUID assignedTo) {
        if (title != null && !title.isBlank()) this.title = title.trim();
        if (dueAt != null) this.dueAt = dueAt;
        if (assignedTo != null) this.assignedTo = assignedTo;
        updatedAt = Instant.now();
    }

    UUID getWorkspaceId() { return workspaceId; }
    UUID getLeadId() { return leadId; }
    UUID getAssignedTo() { return assignedTo; }
    TaskType getType() { return type; }
    String getTitle() { return title; }
    Instant getDueAt() { return dueAt; }
    Instant getCompletedAt() { return completedAt; }
    UUID getSourceCallId() { return sourceCallId; }
    Instant getCreatedAt() { return createdAt; }
}
