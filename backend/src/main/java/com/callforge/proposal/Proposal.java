package com.callforge.proposal;

import com.callforge.shared.AbstractEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "proposals")
class Proposal extends AbstractEntity {

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(nullable = false, updatable = false)
    private String number;

    @Column(name = "lead_id", nullable = false, updatable = false)
    private UUID leadId;

    @Column(name = "deal_id")
    private UUID dealId;

    @Column(nullable = false)
    private String title;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ProposalStatus status;

    @Column(nullable = false, columnDefinition = "bpchar(3)")
    private String currency;

    @Column(nullable = false)
    private String locale;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private String draft;

    @Column(name = "net_total", nullable = false, precision = 14, scale = 2)
    private BigDecimal netTotal = BigDecimal.ZERO;

    @Column(name = "gross_total", nullable = false, precision = 14, scale = 2)
    private BigDecimal grossTotal = BigDecimal.ZERO;

    @Column(name = "current_version", nullable = false)
    private int currentVersion;

    @Column(name = "public_token", nullable = false, updatable = false)
    private String publicToken;

    @Column(name = "owner_id")
    private UUID ownerId;

    @Column(name = "sent_at")
    private Instant sentAt;

    @Column(name = "viewed_at")
    private Instant viewedAt;

    @Column(name = "decided_at")
    private Instant decidedAt;

    @Column(name = "decided_version")
    private Integer decidedVersion;

    @Column(name = "decision_name")
    private String decisionName;

    @Column(name = "decision_note")
    private String decisionNote;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private long version;

    protected Proposal() {
    }

    Proposal(UUID workspaceId, String number, UUID leadId, String currency, String locale, String publicToken, UUID ownerId) {
        this.workspaceId = workspaceId;
        this.number = number;
        this.leadId = leadId;
        this.currency = currency;
        this.locale = locale;
        this.publicToken = publicToken;
        this.ownerId = ownerId;
        this.status = ProposalStatus.DRAFT;
        this.createdAt = Instant.now();
        this.updatedAt = createdAt;
    }

    void edit(String title, UUID dealId, String currency, String draftJson, BigDecimal net, BigDecimal gross) {
        this.title = title.trim();
        this.dealId = dealId;
        if (currency != null) this.currency = currency.toUpperCase();
        this.draft = draftJson;
        this.netTotal = net;
        this.grossTotal = gross;
        touch();
    }

    int markSent() {
        this.currentVersion++;
        this.status = ProposalStatus.SENT;
        this.sentAt = Instant.now();
        this.decidedAt = null;
        this.decidedVersion = null;
        this.decisionName = null;
        this.decisionNote = null;
        touch();
        return currentVersion;
    }

    /** @return true on the first view of the current version */
    boolean markViewed() {
        if (status != ProposalStatus.SENT) return false;
        this.status = ProposalStatus.VIEWED;
        this.viewedAt = Instant.now();
        touch();
        return true;
    }

    void decide(ProposalStatus decision, int versionNo, String name, String note) {
        this.status = decision;
        this.decidedAt = Instant.now();
        this.decidedVersion = versionNo;
        this.decisionName = name;
        this.decisionNote = note;
        touch();
    }

    void setOwnerId(UUID ownerId) { this.ownerId = ownerId; touch(); }

    private void touch() { this.updatedAt = Instant.now(); }

    UUID getWorkspaceId() { return workspaceId; }
    String getNumber() { return number; }
    UUID getLeadId() { return leadId; }
    UUID getDealId() { return dealId; }
    String getTitle() { return title; }
    ProposalStatus getStatus() { return status; }
    String getCurrency() { return currency; }
    String getLocale() { return locale; }
    String getDraft() { return draft; }
    BigDecimal getNetTotal() { return netTotal; }
    BigDecimal getGrossTotal() { return grossTotal; }
    int getCurrentVersion() { return currentVersion; }
    String getPublicToken() { return publicToken; }
    UUID getOwnerId() { return ownerId; }
    Instant getSentAt() { return sentAt; }
    Instant getViewedAt() { return viewedAt; }
    Instant getDecidedAt() { return decidedAt; }
    Integer getDecidedVersion() { return decidedVersion; }
    String getDecisionName() { return decisionName; }
    String getDecisionNote() { return decisionNote; }
    Instant getCreatedAt() { return createdAt; }
    Instant getUpdatedAt() { return updatedAt; }
    long getVersion() { return version; }
}
