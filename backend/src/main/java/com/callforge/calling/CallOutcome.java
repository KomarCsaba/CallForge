package com.callforge.calling;

import com.callforge.lead.LeadStatus;
import com.callforge.shared.AbstractEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "call_outcomes")
class CallOutcome extends AbstractEntity {

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(nullable = false, updatable = false)
    private String code;

    @Column(name = "label_hu", nullable = false)
    private String labelHu;

    @Column(name = "label_en", nullable = false)
    private String labelEn;

    @Column(name = "reached_contact", nullable = false)
    private boolean reachedContact;

    @Column(nullable = false)
    private boolean positive;

    @Column(name = "final", nullable = false)
    private boolean finalOutcome;

    @Column(name = "requires_callback", nullable = false)
    private boolean requiresCallback;

    @Column(nullable = false)
    private boolean suppress;

    @Column(name = "invalid_number", nullable = false)
    private boolean invalidNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "lead_status")
    private LeadStatus leadStatus;

    @Column(columnDefinition = "bpchar(1)")
    private String hotkey;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(nullable = false)
    private boolean active = true;

    protected CallOutcome() {
    }

    CallOutcome(UUID workspaceId, String code) {
        this.workspaceId = workspaceId;
        this.code = code;
    }

    void apply(OutcomeDefinition d) {
        this.labelHu = d.labelHu();
        this.labelEn = d.labelEn();
        this.reachedContact = d.reachedContact();
        this.positive = d.positive();
        this.finalOutcome = d.finalOutcome();
        this.requiresCallback = d.requiresCallback();
        this.suppress = d.suppress();
        this.invalidNumber = d.invalidNumber();
        this.leadStatus = d.leadStatus();
        this.hotkey = d.hotkey() == null || d.hotkey().isBlank() ? null : d.hotkey().substring(0, 1);
        this.sortOrder = d.sortOrder();
        this.active = d.active();
    }

    OutcomeView toView() {
        return new OutcomeView(getId(), code, labelHu, labelEn, reachedContact, positive, finalOutcome,
                requiresCallback, suppress, invalidNumber, leadStatus, hotkey, sortOrder, active);
    }

    UUID getWorkspaceId() { return workspaceId; }
    String getCode() { return code; }
    boolean isReachedContact() { return reachedContact; }
    boolean isPositive() { return positive; }
    boolean isFinalOutcome() { return finalOutcome; }
    boolean isRequiresCallback() { return requiresCallback; }
    boolean isSuppress() { return suppress; }
    boolean isInvalidNumber() { return invalidNumber; }
    LeadStatus getLeadStatus() { return leadStatus; }
    boolean isActive() { return active; }
}
