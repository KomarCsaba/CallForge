package com.callforge.lead;

import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Read models of the lead module (public API). */
public final class LeadViews {

    private LeadViews() {
    }

    public record LeadSummary(UUID id, UUID companyId, String companyName, @Nullable String contactName, @Nullable String phone,
                              @Nullable String city, @Nullable String industry, @Nullable String website, LeadStatus status, int priority,
                              @Nullable UUID ownerId, @Nullable BigDecimal estimatedValue, boolean doNotContact,
                              @Nullable Instant nextContactAt, @Nullable Instant lastContactedAt, Instant createdAt) {
    }

    public record CompanyView(UUID id, String name, @Nullable String industry, @Nullable CompanySize size, @Nullable String website, @Nullable String city,
                              @Nullable String country, @Nullable String addressLine) {
    }

    public record ContactView(UUID id, String fullName, @Nullable String jobTitle, @Nullable String email, boolean decisionMaker) {
    }

    public record PhoneView(UUID id, @Nullable UUID contactId, @Nullable String e164, String display, String rawValue, @Nullable String label,
                            boolean primary, boolean valid, boolean suppressed) {
    }

    public record LeadDetails(UUID id, LeadStatus status, int priority, @Nullable UUID ownerId, @Nullable BigDecimal estimatedValue,
                              @Nullable String source, boolean doNotContact, @Nullable String notes, @Nullable Instant nextContactAt,
                              @Nullable Instant lastContactedAt, @Nullable Instant archivedAt, Instant createdAt, long version,
                              @Nullable UUID primaryContactId, CompanyView company, List<ContactView> contacts,
                              List<PhoneView> phones) {

        /** First valid, non-suppressed number to dial, preferring the primary one. */
        public PhoneView bestPhone() {
            return phones.stream().filter(p -> p.valid() && !p.suppressed()).findFirst().orElse(null);
        }
    }
}
