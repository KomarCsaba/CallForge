package com.callforge.pipeline;

import com.callforge.shared.AbstractEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import com.callforge.pipeline.PipelineViews.StageView;
import java.util.UUID;

@Entity
@Table(name = "pipeline_stages")
class Stage extends AbstractEntity {

    @Column(name = "pipeline_id", nullable = false, updatable = false)
    private UUID pipelineId;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private StageKind kind;

    @Column(nullable = false)
    private int probability;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    protected Stage() {
    }

    Stage(UUID pipelineId, UUID workspaceId) {
        this.pipelineId = pipelineId;
        this.workspaceId = workspaceId;
    }

    void apply(String name, StageKind kind, int probability, int sortOrder) {
        this.name = name.trim();
        this.kind = kind;
        this.probability = probability;
        this.sortOrder = sortOrder;
    }

    StageView toView() {
        return new StageView(getId(), name, kind, probability, sortOrder);
    }

    UUID getPipelineId() { return pipelineId; }
    StageKind getKind() { return kind; }
    int getProbability() { return probability; }
    int getSortOrder() { return sortOrder; }
}
