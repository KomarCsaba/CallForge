package com.callforge.campaign;

import com.callforge.shared.AbstractEntity;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

@Entity
@Table(name = "campaigns")
class Campaign extends AbstractEntity {

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(nullable = false)
    private String name;

    @Column(columnDefinition = "text")
    private String description;

    @Column(name = "offer_name")
    private String offerName;

    @Column(name = "offer_value", precision = 14, scale = 2)
    private BigDecimal offerValue;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private CampaignStatus status;

    @Column(name = "call_goal")
    private Integer callGoal;

    @Column(name = "daily_call_goal")
    private Integer dailyCallGoal;

    @Column(name = "revenue_goal", precision = 14, scale = 2)
    private BigDecimal revenueGoal;

    @Column(name = "max_attempts", nullable = false)
    private int maxAttempts;

    @Column(name = "retry_delay_business_days", nullable = false)
    private int retryDelayBusinessDays;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "campaign_members", joinColumns = @JoinColumn(name = "campaign_id"))
    @Column(name = "user_id")
    private Set<UUID> memberIds = new HashSet<>();

    @Column(name = "created_by")
    private UUID createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private long version;

    protected Campaign() {
    }

    Campaign(UUID workspaceId, UUID createdBy) {
        this.workspaceId = workspaceId;
        this.createdBy = createdBy;
        this.status = CampaignStatus.DRAFT;
        this.createdAt = Instant.now();
        this.updatedAt = createdAt;
    }

    void apply(CampaignCommand cmd) {
        this.name = cmd.name().trim();
        this.description = cmd.description();
        this.offerName = cmd.offerName();
        this.offerValue = cmd.offerValue();
        this.callGoal = cmd.callGoal();
        this.dailyCallGoal = cmd.dailyCallGoal();
        this.revenueGoal = cmd.revenueGoal();
        this.maxAttempts = cmd.maxAttempts() == null ? 3 : cmd.maxAttempts();
        this.retryDelayBusinessDays = cmd.retryDelayBusinessDays() == null ? 2 : cmd.retryDelayBusinessDays();
        this.memberIds.clear();
        if (cmd.memberIds() != null) this.memberIds.addAll(cmd.memberIds());
        this.updatedAt = Instant.now();
    }

    void changeStatus(CampaignStatus status) {
        this.status = status;
        this.updatedAt = Instant.now();
    }

    CampaignView toView() {
        return new CampaignView(getId(), name, description, offerName, offerValue, status, callGoal, dailyCallGoal,
                revenueGoal, maxAttempts, retryDelayBusinessDays, Set.copyOf(memberIds), createdAt);
    }

    UUID getWorkspaceId() { return workspaceId; }
    CampaignStatus getStatus() { return status; }
    Set<UUID> getMemberIds() { return memberIds; }
}
