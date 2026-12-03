package com.callforge.proposal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** The workspace's letterhead on proposals. */
@Entity
@Table(name = "proposal_branding")
class Branding {

    @Id
    @Column(name = "workspace_id")
    private UUID workspaceId;

    @Column(name = "company_name")
    private String companyName;
    private String address;
    @Column(name = "tax_number")
    private String taxNumber;
    private String email;
    private String phone;
    private String website;
    @Column(name = "accent_color")
    private String accentColor;
    @Column(name = "footer_text")
    private String footerText;
    @Column(name = "default_terms")
    private String defaultTerms;
    @Column(name = "default_vat_rate", nullable = false, precision = 5, scale = 2)
    private BigDecimal defaultVatRate = BigDecimal.valueOf(27);
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Branding() {
    }

    Branding(UUID workspaceId) {
        this.workspaceId = workspaceId;
        this.updatedAt = Instant.now();
    }

    void apply(ProposalViews.BrandingView v) {
        this.companyName = v.companyName();
        this.address = v.address();
        this.taxNumber = v.taxNumber();
        this.email = v.email();
        this.phone = v.phone();
        this.website = v.website();
        this.accentColor = v.accentColor();
        this.footerText = v.footerText();
        this.defaultTerms = v.defaultTerms();
        this.defaultVatRate = v.defaultVatRate() == null ? BigDecimal.valueOf(27) : v.defaultVatRate();
        this.updatedAt = Instant.now();
    }

    ProposalViews.BrandingView toView() {
        return new ProposalViews.BrandingView(companyName, address, taxNumber, email, phone, website, accentColor,
                footerText, defaultTerms, defaultVatRate);
    }
}
