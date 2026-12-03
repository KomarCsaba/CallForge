package com.callforge.calling;

import com.callforge.shared.AbstractEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "calls")
class Call extends AbstractEntity {

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "session_id")
    private UUID sessionId;

    @Column(name = "campaign_id")
    private UUID campaignId;

    @Column(name = "lead_id", nullable = false, updatable = false)
    private UUID leadId;

    @Column(name = "queue_item_id")
    private UUID queueItemId;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "phone_e164")
    private String phoneE164;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private CallMode mode;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt;

    @Column(name = "ended_at")
    private Instant endedAt;

    @Column(name = "duration_seconds")
    private Integer durationSeconds;

    @Column(name = "outcome_id")
    private UUID outcomeId;

    @Column(columnDefinition = "text")
    private String notes;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Written by the telephony webhook (cloud calls), read here only. */
    @Column(name = "provider_duration_seconds", insertable = false, updatable = false)
    private Integer providerDurationSeconds;

    protected Call() {
    }

    Call(UUID workspaceId, UUID userId, UUID leadId, UUID campaignId, UUID sessionId, UUID queueItemId,
         String phoneE164, CallMode mode) {
        this.workspaceId = workspaceId;
        this.userId = userId;
        this.leadId = leadId;
        this.campaignId = campaignId;
        this.sessionId = sessionId;
        this.queueItemId = queueItemId;
        this.phoneE164 = phoneE164;
        this.mode = mode;
        this.startedAt = Instant.now();
        this.createdAt = startedAt;
    }

    void complete(UUID outcomeId, String notes, Integer durationSeconds) {
        this.outcomeId = outcomeId;
        this.notes = notes;
        this.endedAt = Instant.now();
        // For a cloud call the provider knows the real talk time; otherwise trust the client's timer.
        this.durationSeconds = providerDurationSeconds != null ? providerDurationSeconds
                : durationSeconds != null ? durationSeconds
                : (int) Duration.between(startedAt, endedAt).toSeconds();
    }

    boolean isCompleted() { return outcomeId != null; }
    UUID getWorkspaceId() { return workspaceId; }
    UUID getSessionId() { return sessionId; }
    UUID getCampaignId() { return campaignId; }
    UUID getLeadId() { return leadId; }
    UUID getQueueItemId() { return queueItemId; }
    UUID getUserId() { return userId; }
    String getPhoneE164() { return phoneE164; }
    CallMode getMode() { return mode; }
    Instant getStartedAt() { return startedAt; }
    Instant getEndedAt() { return endedAt; }
    Integer getDurationSeconds() { return durationSeconds; }
    UUID getOutcomeId() { return outcomeId; }
    String getNotes() { return notes; }
}
