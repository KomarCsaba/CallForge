package com.callforge.workspace;

import com.callforge.shared.AbstractEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;

@Entity
@Table(name = "workspaces")
class Workspace extends AbstractEntity {

    @Column(nullable = false)
    private String name;

    @Column(name = "default_region", nullable = false, columnDefinition = "bpchar(2)")
    private String defaultRegion;

    @Column(nullable = false, columnDefinition = "bpchar(3)")
    private String currency;

    @Column(nullable = false)
    private String timezone;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private long version;

    protected Workspace() {
    }

    Workspace(String name, String defaultRegion, String currency, String timezone) {
        this.createdAt = Instant.now();
        update(name, defaultRegion, currency, timezone);
    }

    void update(String name, String defaultRegion, String currency, String timezone) {
        this.name = name.trim();
        this.defaultRegion = defaultRegion.toUpperCase();
        this.currency = currency.toUpperCase();
        this.timezone = timezone;
        this.updatedAt = Instant.now();
    }

    String getName() { return name; }
    String getDefaultRegion() { return defaultRegion; }
    String getCurrency() { return currency; }
    String getTimezone() { return timezone; }
}
