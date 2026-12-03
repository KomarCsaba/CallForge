package com.callforge.pipeline;

import com.callforge.shared.AbstractEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "pipelines")
class Pipeline extends AbstractEntity {

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(nullable = false)
    private String name;

    @Column(name = "is_default", nullable = false)
    private boolean defaultPipeline;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Version
    private long version;

    protected Pipeline() {
    }

    Pipeline(UUID workspaceId, String name, boolean defaultPipeline) {
        this.workspaceId = workspaceId;
        this.name = name;
        this.defaultPipeline = defaultPipeline;
        this.createdAt = Instant.now();
    }

    UUID getWorkspaceId() { return workspaceId; }
    String getName() { return name; }
    void setName(String name) { this.name = name; }
    boolean isDefaultPipeline() { return defaultPipeline; }
    Instant getCreatedAt() { return createdAt; }
}
