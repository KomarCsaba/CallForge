package com.callforge.lead;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Read models of the lead module (public API). */
public final class LeadViews {

    private LeadViews() {
    }

    public record LeadSummary(UUID id, UUID companyId, String companyName, String contactName, String phone,
                              String city, String industry, String website, LeadStatus status, int priority,
                              UUID ownerId, BigDecimal estimatedValue, boolean doNotContact,
                              Instant nextContactAt, Instant lastContactedAt, Instant createdAt) {
    }

    public record CompanyView(UUID id, String name, String industry, CompanySize size, String website, String city,
                              String country, String addressLine) {
    }

    public record ContactView(UUID id, String fullName, String jobTitle, String email, boolean decisionMaker) {
    }

    public record PhoneView(UUID id, UUID contactId, String e164, String display, String rawValue, String label,
                            boolean primary, boolean valid, boolean suppressed) {
    }

    public record LeadDetails(UUID id, LeadStatus status, int priority, UUID ownerId, BigDecimal estimatedValue,
                              String source, boolean doNotContact, String notes, Instant nextContactAt,
                              Instant lastContactedAt, Instant archivedAt, Instant createdAt, long version,
                              UUID primaryContactId, CompanyView company, List<ContactView> contacts,
                              List<PhoneView> phones) {

        /** First valid, non-suppressed number to dial, preferring the primary one. */
        public PhoneView bestPhone() {
            return phones.stream().filter(p -> p.valid() && !p.suppressed()).findFirst().orElse(null);
        }
    }
}
