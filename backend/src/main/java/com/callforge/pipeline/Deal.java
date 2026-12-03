package com.callforge.pipeline;

import com.callforge.shared.AbstractEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import com.callforge.pipeline.PipelineViews.DealView;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "deals")
class Deal extends AbstractEntity {

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "pipeline_id", nullable = false)
    private UUID pipelineId;

    @Column(name = "stage_id", nullable = false)
    private UUID stageId;

    @Column(name = "lead_id", nullable = false, updatable = false)
    private UUID leadId;

    @Column(name = "contact_id")
    private UUID contactId;

    @Column(name = "campaign_id")
    private UUID campaignId;

    @Column(name = "owner_id")
    private UUID ownerId;

    @Column(nullable = false)
    private String title;

    @Column(precision = 14, scale = 2)
    private BigDecimal value;

    @Column(nullable = false, columnDefinition = "bpchar(3)")
    private String currency;

    private Integer probability;

    @Column(name = "expected_close_date")
    private LocalDate expectedCloseDate;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private DealStatus status;

    @Column(name = "won_at")
    private Instant wonAt;

    @Column(name = "lost_at")
    private Instant lostAt;

    @Column(name = "lost_reason")
    private String lostReason;

    @Column(name = "collected_revenue", nullable = false, precision = 14, scale = 2)
    private BigDecimal collectedRevenue = BigDecimal.ZERO;

    @Column(columnDefinition = "text")
    private String notes;

    @Column(nullable = false)
    private double position;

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

    protected Deal() {
    }

    Deal(UUID workspaceId, UUID pipelineId, UUID leadId, String currency, UUID createdBy, UUID sourceCallId) {
        this.workspaceId = workspaceId;
        this.pipelineId = pipelineId;
        this.leadId = leadId;
        this.currency = currency;
        this.createdBy = createdBy;
        this.sourceCallId = sourceCallId;
        this.status = DealStatus.OPEN;
        this.createdAt = Instant.now();
        this.updatedAt = createdAt;
    }

    void apply(DealCommands.SaveDeal cmd) {
        this.title = cmd.title().trim();
        this.value = cmd.value();
        if (cmd.currency() != null) this.currency = cmd.currency().toUpperCase();
        this.probability = cmd.probability();
        this.expectedCloseDate = cmd.expectedCloseDate();
        this.ownerId = cmd.ownerId();
        this.contactId = cmd.contactId();
        this.campaignId = cmd.campaignId() != null ? cmd.campaignId() : campaignId;
        this.notes = cmd.notes();
        if (cmd.collectedRevenue() != null) this.collectedRevenue = cmd.collectedRevenue();
        touch();
    }

    /** Moves the deal; the stage kind decides the deal status. */
    void moveTo(Stage stage, double position, String lostReason) {
        this.stageId = stage.getId();
        this.pipelineId = stage.getPipelineId();
        this.position = position;
        DealStatus target = switch (stage.getKind()) {
            case OPEN -> DealStatus.OPEN;
            case WON -> DealStatus.WON;
            case LOST -> DealStatus.LOST;
        };
        if (target != status) {
            this.wonAt = target == DealStatus.WON ? Instant.now() : null;
            this.lostAt = target == DealStatus.LOST ? Instant.now() : null;
            this.status = target;
        }
        this.lostReason = target == DealStatus.LOST ? (lostReason != null ? lostReason : this.lostReason) : null;
        touch();
    }

    void touch() {
        this.updatedAt = Instant.now();
    }

    DealView toView(String companyName, Stage stage) {
        int effectiveProbability = probability != null ? probability : stage.getProbability();
        return new DealView(getId(), pipelineId, stageId, leadId, companyName, contactId, campaignId, ownerId, title,
                value, currency, probability, effectiveProbability, expectedCloseDate, status, wonAt, lostAt,
                lostReason, collectedRevenue, notes, position, createdAt, updatedAt, version);
    }

    UUID getWorkspaceId() { return workspaceId; }
    UUID getStageId() { return stageId; }
    UUID getLeadId() { return leadId; }
    UUID getOwnerId() { return ownerId; }
    DealStatus getStatus() { return status; }
    BigDecimal getValue() { return value; }
    void setValue(BigDecimal value) { this.value = value; touch(); }
    void setValueIfMissing(BigDecimal value) { if (this.value == null) this.value = value; }
    void setTitle(String title) { this.title = title; }
    void setOwnerId(UUID ownerId) { this.ownerId = ownerId; }
    void setCampaignId(UUID campaignId) { this.campaignId = campaignId; }
}
