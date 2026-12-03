package com.callforge.lead;

import com.callforge.shared.AbstractEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "contacts")
class Contact extends AbstractEntity {

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "full_name", nullable = false)
    private String fullName;

    @Column(name = "job_title")
    private String jobTitle;

    private String email;

    @Column(name = "is_decision_maker", nullable = false)
    private boolean decisionMaker;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private long version;

    protected Contact() {
    }

    Contact(UUID workspaceId, UUID companyId, String fullName) {
        this.workspaceId = workspaceId;
        this.companyId = companyId;
        this.fullName = fullName.trim();
        this.createdAt = Instant.now();
        this.updatedAt = createdAt;
    }

    void update(String fullName, String jobTitle, String email, boolean decisionMaker) {
        if (fullName != null && !fullName.isBlank()) this.fullName = fullName.trim();
        this.jobTitle = Company.blankToNull(jobTitle);
        this.email = email == null || email.isBlank() ? null : email.trim().toLowerCase();
        this.decisionMaker = decisionMaker;
        this.updatedAt = Instant.now();
    }

    UUID getCompanyId() { return companyId; }
    String getFullName() { return fullName; }
    String getJobTitle() { return jobTitle; }
    String getEmail() { return email; }
    boolean isDecisionMaker() { return decisionMaker; }
}
