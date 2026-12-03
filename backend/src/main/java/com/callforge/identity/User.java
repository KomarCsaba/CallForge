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

    @Column(name = "totp_secret")
    private String totpSecret;

    @Column(name = "totp_pending_secret")
    private String totpPendingSecret;

    @Column(name = "totp_enabled_at")
    private Instant totpEnabledAt;

    @Column(name = "totp_last_step")
    private Long totpLastStep;

    @Column(name = "password_changed_at")
    private Instant passwordChangedAt;

    @Column(name = "disabled_at")
    private Instant disabledAt;

    @Column(name = "disabled_reason")
    private String disabledReason;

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

    String getTotpSecret() { return totpSecret; }
    String getTotpPendingSecret() { return totpPendingSecret; }
    boolean isTotpEnabled() { return totpEnabledAt != null && totpSecret != null; }
    long getTotpLastStep() { return totpLastStep == null ? Long.MIN_VALUE : totpLastStep; }

    void beginTotpEnrolment(String encryptedSecret) {
        this.totpPendingSecret = encryptedSecret;
        this.updatedAt = Instant.now();
    }

    void enableTotp(long acceptedStep) {
        this.totpSecret = totpPendingSecret;
        this.totpPendingSecret = null;
        this.totpEnabledAt = Instant.now();
        this.totpLastStep = acceptedStep;
        this.updatedAt = Instant.now();
    }

    void disableTotp() {
        this.totpSecret = null;
        this.totpPendingSecret = null;
        this.totpEnabledAt = null;
        this.totpLastStep = null;
        this.updatedAt = Instant.now();
    }

    void acceptTotpStep(long step) {
        this.totpLastStep = step;
    }

    void changePassword(String newHash) {
        this.passwordHash = newHash;
        this.passwordChangedAt = Instant.now();
        this.updatedAt = this.passwordChangedAt;
    }

    void disable(String reason) {
        this.disabledAt = Instant.now();
        this.disabledReason = reason;
        this.updatedAt = disabledAt;
    }

    void enable() {
        this.disabledAt = null;
        this.disabledReason = null;
        this.updatedAt = Instant.now();
    }

    boolean isDisabled() {
        return disabledAt != null;
    }

    UserSummary toSummary() {
        return new UserSummary(getId(), email, fullName, locale);
    }
}
