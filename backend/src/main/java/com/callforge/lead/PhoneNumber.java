package com.callforge.lead;

import com.callforge.shared.AbstractEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "phone_numbers")
class PhoneNumber extends AbstractEntity {

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "contact_id")
    private UUID contactId;

    private String e164;

    @Column(name = "raw_value", nullable = false)
    private String rawValue;

    private String label;

    @Column(name = "is_primary", nullable = false)
    private boolean primary;

    @Column(name = "is_valid", nullable = false)
    private boolean valid;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected PhoneNumber() {
    }

    PhoneNumber(UUID workspaceId, UUID companyId, UUID contactId, String rawValue, String region, String label,
                boolean primary) {
        this.workspaceId = workspaceId;
        this.companyId = companyId;
        this.contactId = contactId;
        this.rawValue = rawValue.trim();
        this.e164 = PhoneNumbers.toE164(rawValue, region).orElse(null);
        this.valid = e164 != null;
        this.label = Company.blankToNull(label);
        this.primary = primary;
        this.createdAt = Instant.now();
    }

    void markInvalid() { this.valid = false; this.primary = false; }
    void setPrimary(boolean primary) { this.primary = primary; }

    UUID getCompanyId() { return companyId; }
    UUID getContactId() { return contactId; }
    String getE164() { return e164; }
    String getRawValue() { return rawValue; }
    String getLabel() { return label; }
    boolean isPrimary() { return primary; }
    boolean isValid() { return valid; }

    /** The value to dial: E.164 when known, otherwise what the user entered. */
    String dialable() { return e164 != null ? e164 : rawValue; }
}
