package com.callforge.script;

import com.callforge.shared.AbstractEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "objections")
class Objection extends AbstractEntity {

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(nullable = false, columnDefinition = "text")
    private String objection;

    @Column(nullable = false, columnDefinition = "text")
    private String response;

    private String category;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Objection() {
    }

    Objection(UUID workspaceId) {
        this.workspaceId = workspaceId;
        this.createdAt = Instant.now();
    }

    void apply(ScriptViews.SaveObjection cmd) {
        this.objection = cmd.objection().trim();
        this.response = cmd.response().trim();
        this.category = cmd.category() == null || cmd.category().isBlank() ? null : cmd.category().trim();
        this.sortOrder = cmd.sortOrder() == null ? 0 : cmd.sortOrder();
        this.updatedAt = Instant.now();
    }

    ScriptViews.ObjectionView toView() {
        return new ScriptViews.ObjectionView(getId(), objection, response, category, sortOrder);
    }
}
