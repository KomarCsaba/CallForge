package com.callforge.pipeline;

import com.callforge.shared.AbstractEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import com.callforge.pipeline.PipelineViews.StageChangeView;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "deal_stage_history")
class DealStageChange extends AbstractEntity {

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "deal_id", nullable = false, updatable = false)
    private UUID dealId;

    @Column(name = "from_stage_id", updatable = false)
    private UUID fromStageId;

    @Column(name = "to_stage_id", nullable = false, updatable = false)
    private UUID toStageId;

    @Column(name = "changed_by", updatable = false)
    private UUID changedBy;

    @Column(name = "changed_at", nullable = false, updatable = false)
    private Instant changedAt;

    protected DealStageChange() {
    }

    DealStageChange(UUID workspaceId, UUID dealId, UUID fromStageId, UUID toStageId, UUID changedBy) {
        this.workspaceId = workspaceId;
        this.dealId = dealId;
        this.fromStageId = fromStageId;
        this.toStageId = toStageId;
        this.changedBy = changedBy;
        this.changedAt = Instant.now();
    }

    StageChangeView toView() {
        return new StageChangeView(fromStageId, toStageId, changedBy, changedAt);
    }
}
