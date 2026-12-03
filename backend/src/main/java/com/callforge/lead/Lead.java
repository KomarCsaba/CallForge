package com.callforge.lead;

import com.callforge.shared.AbstractEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "leads")
class Lead extends AbstractEntity {

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "primary_contact_id")
    private UUID primaryContactId;

    @Column(name = "owner_id")
    private UUID ownerId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private LeadStatus status;

    @Column(nullable = false)
    private short priority = 1;

    @Column(name = "estimated_value", precision = 14, scale = 2)
    private BigDecimal estimatedValue;

    private String source;

    @Column(name = "do_not_contact", nullable = false)
    private boolean doNotContact;

    @Column(columnDefinition = "text")
    private String notes;

    @Column(name = "next_contact_at")
    private Instant nextContactAt;

    @Column(name = "last_contacted_at")
    private Instant lastContactedAt;

    @Column(name = "archived_at")
    private Instant archivedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private long version;

    protected Lead() {
    }

    Lead(UUID workspaceId, UUID companyId, String source) {
        this.workspaceId = workspaceId;
        this.companyId = companyId;
        this.status = LeadStatus.NEW;
        this.source = Company.blankToNull(source);
        this.createdAt = Instant.now();
        this.updatedAt = createdAt;
    }

    /** Changes the status and returns the previous one, or null if unchanged. */
    LeadStatus changeStatus(LeadStatus newStatus) {
        if (newStatus == null || newStatus == status) return null;
        LeadStatus previous = status;
        status = newStatus;
        touch();
        return previous;
    }

    void touch() { this.updatedAt = Instant.now(); }

    UUID getWorkspaceId() { return workspaceId; }
    UUID getCompanyId() { return companyId; }
    UUID getPrimaryContactId() { return primaryContactId; }
    void setPrimaryContactId(UUID id) { this.primaryContactId = id; }
    UUID getOwnerId() { return ownerId; }
    void setOwnerId(UUID ownerId) { this.ownerId = ownerId; touch(); }
    LeadStatus getStatus() { return status; }
    int getPriority() { return priority; }
    void setPriority(int priority) { this.priority = (short) Math.max(0, Math.min(3, priority)); }
    BigDecimal getEstimatedValue() { return estimatedValue; }
    void setEstimatedValue(BigDecimal v) { this.estimatedValue = v; }
    String getSource() { return source; }
    void setSource(String source) { this.source = Company.blankToNull(source); }
    boolean isDoNotContact() { return doNotContact; }
    void setDoNotContact(boolean v) { this.doNotContact = v; touch(); }
    String getNotes() { return notes; }
    void setNotes(String notes) { this.notes = notes; }
    Instant getNextContactAt() { return nextContactAt; }
    void setNextContactAt(Instant t) { this.nextContactAt = t; }
    Instant getLastContactedAt() { return lastContactedAt; }
    void setLastContactedAt(Instant t) { this.lastContactedAt = t; }
    Instant getArchivedAt() { return archivedAt; }
    void archive() { this.archivedAt = Instant.now(); touch(); }
    void unarchive() { this.archivedAt = null; touch(); }
    Instant getCreatedAt() { return createdAt; }
    long getVersion() { return version; }
}
