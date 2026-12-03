package com.callforge.identity;

import com.callforge.shared.AbstractEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;

@Entity
@Table(name = "users")
class User extends AbstractEntity {

    @Column(nullable = false)
    private String email;

    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    @Column(name = "full_name", nullable = false)
    private String fullName;

    @Column(nullable = false)
    private String locale;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private long version;

    protected User() {
    }

    User(String email, String passwordHash, String fullName, String locale) {
        this.email = email.trim().toLowerCase();
        this.passwordHash = passwordHash;
        this.fullName = fullName.trim();
        this.locale = locale;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    String getEmail() { return email; }
    String getPasswordHash() { return passwordHash; }
    String getFullName() { return fullName; }
    String getLocale() { return locale; }

    void updateProfile(String fullName, String locale) {
        this.fullName = fullName.trim();
        this.locale = locale;
        this.updatedAt = Instant.now();
    }

    UserSummary toSummary() {
        return new UserSummary(getId(), email, fullName, locale);
    }
}
