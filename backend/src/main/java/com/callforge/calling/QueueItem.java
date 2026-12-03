package com.callforge.calling;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** A lead's place in a campaign's call queue. Rows are inserted with SQL (bulk, idempotent). */
@Entity
@Table(name = "call_queue_items")
class QueueItem {

    @Id
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "campaign_id", nullable = false, updatable = false)
    private UUID campaignId;

    @Column(name = "lead_id", nullable = false, updatable = false)
    private UUID leadId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private QueueStatus status;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "assigned_to")
    private UUID assignedTo;

    @Column(name = "next_attempt_at")
    private Instant nextAttemptAt;

    @Column(name = "locked_by")
    private UUID lockedBy;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    @Column(name = "last_outcome_id")
    private UUID lastOutcomeId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected QueueItem() {
    }

    boolean isLockedBy(UUID userId, Instant now) {
        return status == QueueStatus.IN_PROGRESS && userId.equals(lockedBy)
                && lockedUntil != null && lockedUntil.isAfter(now);
    }

    void recordAttempt(UUID outcomeId) {
        attempts++;
        lastOutcomeId = outcomeId;
    }

    void finish(QueueStatus finalStatus) {
        status = finalStatus;
        nextAttemptAt = null;
        release();
    }

    void reschedule(Instant at, UUID assignTo) {
        status = QueueStatus.PENDING;
        nextAttemptAt = at;
        assignedTo = assignTo;
        release();
    }

    private void release() {
        lockedBy = null;
        lockedUntil = null;
        updatedAt = Instant.now();
    }

    UUID getId() { return id; }
    UUID getWorkspaceId() { return workspaceId; }
    UUID getCampaignId() { return campaignId; }
    UUID getLeadId() { return leadId; }
    QueueStatus getStatus() { return status; }
    int getAttempts() { return attempts; }
    UUID getAssignedTo() { return assignedTo; }
    Instant getNextAttemptAt() { return nextAttemptAt; }
}
