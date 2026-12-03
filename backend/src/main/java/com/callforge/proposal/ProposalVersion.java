package com.callforge.proposal;

import com.callforge.shared.AbstractEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Immutable snapshot of what the customer received. */
@Entity
@Table(name = "proposal_versions")
class ProposalVersion extends AbstractEntity {

    @Column(name = "proposal_id", nullable = false, updatable = false)
    private UUID proposalId;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "version_no", nullable = false, updatable = false)
    private int versionNo;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, updatable = false, columnDefinition = "jsonb")
    private String snapshot;

    @Column(name = "net_total", nullable = false, updatable = false, precision = 14, scale = 2)
    private BigDecimal netTotal;

    @Column(name = "gross_total", nullable = false, updatable = false, precision = 14, scale = 2)
    private BigDecimal grossTotal;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ProposalVersion() {
    }

    ProposalVersion(UUID proposalId, UUID workspaceId, int versionNo, String snapshot, BigDecimal netTotal,
                    BigDecimal grossTotal, UUID createdBy) {
        this.proposalId = proposalId;
        this.workspaceId = workspaceId;
        this.versionNo = versionNo;
        this.snapshot = snapshot;
        this.netTotal = netTotal;
        this.grossTotal = grossTotal;
        this.createdBy = createdBy;
        this.createdAt = Instant.now();
    }

    int getVersionNo() { return versionNo; }
    String getSnapshot() { return snapshot; }
    BigDecimal getNetTotal() { return netTotal; }
    BigDecimal getGrossTotal() { return grossTotal; }
    UUID getCreatedBy() { return createdBy; }
    Instant getCreatedAt() { return createdAt; }
}
