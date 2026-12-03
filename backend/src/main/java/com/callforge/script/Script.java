package com.callforge.script;

import com.callforge.shared.AbstractEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "scripts")
class Script extends AbstractEntity {

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(nullable = false)
    private String name;

    @Column(columnDefinition = "text")
    private String description;

    @Column(name = "current_version", nullable = false)
    private int currentVersion;

    @Column(name = "archived_at")
    private Instant archivedAt;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private long version;

    protected Script() {
    }

    Script(UUID workspaceId, UUID createdBy) {
        this.workspaceId = workspaceId;
        this.createdBy = createdBy;
        this.createdAt = Instant.now();
        this.updatedAt = createdAt;
    }

    int nextVersion(String name, String description) {
        this.name = name.trim();
        this.description = description;
        this.currentVersion++;
        this.updatedAt = Instant.now();
        return currentVersion;
    }

    void setArchived(boolean archived) {
        this.archivedAt = archived ? Instant.now() : null;
        this.updatedAt = Instant.now();
    }

    UUID getWorkspaceId() { return workspaceId; }
    String getName() { return name; }
    String getDescription() { return description; }
    int getCurrentVersion() { return currentVersion; }
    Instant getArchivedAt() { return archivedAt; }
    Instant getUpdatedAt() { return updatedAt; }
    long getVersion() { return version; }
}
