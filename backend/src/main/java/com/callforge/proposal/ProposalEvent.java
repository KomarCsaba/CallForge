package com.callforge.proposal;

import com.callforge.shared.AbstractEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "proposal_events")
class ProposalEvent extends AbstractEntity {

    enum Type { CREATED, UPDATED, SENT, VIEWED, ACCEPTED, REJECTED, PDF_DOWNLOADED }

    @Column(name = "proposal_id", nullable = false, updatable = false)
    private UUID proposalId;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(nullable = false, updatable = false)
    private String type;

    @Column(name = "version_no", updatable = false)
    private Integer versionNo;

    @Column(name = "actor_id", updatable = false)
    private UUID actorId;

    @Column(updatable = false)
    private String detail;

    @Column(name = "ip_address", updatable = false)
    private String ipAddress;

    @Column(name = "user_agent", updatable = false)
    private String userAgent;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ProposalEvent() {
    }

    ProposalEvent(Proposal proposal, Type type, Integer versionNo, UUID actorId, String detail, ClientInfo client) {
        this.proposalId = proposal.getId();
        this.workspaceId = proposal.getWorkspaceId();
        this.type = type.name();
        this.versionNo = versionNo;
        this.actorId = actorId;
        this.detail = detail;
        this.ipAddress = client == null ? null : client.ip();
        this.userAgent = client == null || client.userAgent() == null ? null
                : client.userAgent().substring(0, Math.min(300, client.userAgent().length()));
        this.createdAt = Instant.now();
    }

    ProposalViews.ProposalEventView toView() {
        return new ProposalViews.ProposalEventView(type, versionNo, actorId, detail, createdAt);
    }

    String getType() { return type; }
    Instant getCreatedAt() { return createdAt; }
}
