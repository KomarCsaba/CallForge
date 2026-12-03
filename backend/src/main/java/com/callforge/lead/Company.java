package com.callforge.lead;

import com.callforge.shared.AbstractEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "companies")
class Company extends AbstractEntity {

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(nullable = false)
    private String name;
    private String industry;

    @Enumerated(EnumType.STRING)
    @Column(name = "size_category")
    private CompanySize size;

    private String website;
    private String city;

    @Column(columnDefinition = "bpchar(2)")
    private String country;

    @Column(name = "address_line")
    private String addressLine;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private long version;

    protected Company() {
    }

    Company(UUID workspaceId, String name) {
        this.workspaceId = workspaceId;
        this.name = name.trim();
        this.createdAt = Instant.now();
        this.updatedAt = createdAt;
    }

    void update(String name, String industry, CompanySize size, String website, String city, String country,
                String addressLine) {
        if (name != null && !name.isBlank()) this.name = name.trim();
        this.industry = blankToNull(industry);
        this.size = size;
        this.website = normalizeWebsite(website);
        this.city = blankToNull(city);
        this.country = country == null || country.isBlank() ? null : country.trim().toUpperCase();
        this.addressLine = blankToNull(addressLine);
        this.updatedAt = Instant.now();
    }

    static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    static String normalizeWebsite(String url) {
        String s = blankToNull(url);
        if (s == null) return null;
        return s.matches("(?i)^https?://.*") ? s : "https://" + s;
    }

    UUID getWorkspaceId() { return workspaceId; }
    String getName() { return name; }
    String getIndustry() { return industry; }
    CompanySize getSize() { return size; }
    String getWebsite() { return website; }
    String getCity() { return city; }
    String getCountry() { return country; }
    String getAddressLine() { return addressLine; }
}
