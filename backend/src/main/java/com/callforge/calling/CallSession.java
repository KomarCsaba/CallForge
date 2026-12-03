package com.callforge.calling;

import com.callforge.shared.AbstractEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "call_sessions")
class CallSession extends AbstractEntity {

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "campaign_id", nullable = false, updatable = false)
    private UUID campaignId;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "started_at", nullable = false, updatable = false)
    private Instant startedAt;

    @Column(name = "ended_at")
    private Instant endedAt;

    protected CallSession() {
    }

    CallSession(UUID workspaceId, UUID campaignId, UUID userId) {
        this.workspaceId = workspaceId;
        this.campaignId = campaignId;
        this.userId = userId;
        this.startedAt = Instant.now();
    }

    void end() {
        if (endedAt == null) endedAt = Instant.now();
    }

    boolean isActive() { return endedAt == null; }
    UUID getWorkspaceId() { return workspaceId; }
    UUID getCampaignId() { return campaignId; }
    UUID getUserId() { return userId; }
    Instant getStartedAt() { return startedAt; }
    Instant getEndedAt() { return endedAt; }
}
