package com.callforge.lead;

import com.callforge.shared.AbstractEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "suppression_entries")
class SuppressionEntry extends AbstractEntity {

    @Column(name = "workspace_id", nullable = false)
    private UUID workspaceId;

    @Column(nullable = false)
    private String e164;

    private String reason;

    @Column(name = "created_by")
    private UUID createdBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected SuppressionEntry() {
    }

    SuppressionEntry(UUID workspaceId, String e164, String reason, UUID createdBy) {
        this.workspaceId = workspaceId;
        this.e164 = e164;
        this.reason = reason;
        this.createdBy = createdBy;
        this.createdAt = Instant.now();
    }
}
