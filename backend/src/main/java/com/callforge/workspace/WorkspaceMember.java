package com.callforge.workspace;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "workspace_members")
class WorkspaceMember {

    @Embeddable
    record Id(@Column(name = "workspace_id") UUID workspaceId, @Column(name = "user_id") UUID userId)
            implements Serializable {
    }

    @EmbeddedId
    private Id id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private WorkspaceRole role;

    @Column(name = "daily_call_goal")
    private Integer dailyCallGoal;

    @Column(name = "joined_at", nullable = false, updatable = false)
    private Instant joinedAt;

    protected WorkspaceMember() {
    }

    WorkspaceMember(UUID workspaceId, UUID userId, WorkspaceRole role) {
        this.id = new Id(workspaceId, userId);
        this.role = role;
        this.joinedAt = Instant.now();
    }

    Id getId() { return id; }
    WorkspaceRole getRole() { return role; }
    Integer getDailyCallGoal() { return dailyCallGoal; }
    Instant getJoinedAt() { return joinedAt; }

    void changeRole(WorkspaceRole role) { this.role = role; }
    void setDailyCallGoal(Integer goal) { this.dailyCallGoal = goal; }
}
