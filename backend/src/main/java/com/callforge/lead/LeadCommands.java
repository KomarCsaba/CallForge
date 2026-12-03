package com.callforge.lead;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Write models of the lead module (public API). */
public final class LeadCommands {

    private LeadCommands() {
    }

    public record CreateLead(@NotBlank @Size(max = 300) String companyName,
                             @Size(max = 150) String industry,
                             CompanySize size,
                             @Size(max = 500) String website,
                             @Size(max = 150) String city,
                             @Size(max = 2) String country,
                             @Size(max = 300) String addressLine,
                             @Size(max = 200) String contactName,
                             @Size(max = 150) String jobTitle,
                             @Email @Size(max = 320) String email,
                             @Size(max = 50) String phone,
                             @Size(max = 150) String source,
                             @Min(0) @Max(3) Integer priority,
                             @PositiveOrZero BigDecimal estimatedValue,
                             UUID ownerId,
                             String notes) {
    }

    public record UpdateLead(@NotBlank @Size(max = 300) String companyName,
                             @Size(max = 150) String industry,
                             CompanySize size,
                             @Size(max = 500) String website,
                             @Size(max = 150) String city,
                             @Size(max = 2) String country,
                             @Size(max = 300) String addressLine,
                             LeadStatus status,
                             @Min(0) @Max(3) int priority,
                             @PositiveOrZero BigDecimal estimatedValue,
                             @Size(max = 150) String source,
                             UUID ownerId,
                             boolean doNotContact,
                             String notes,
                             Instant nextContactAt) {
    }

    public record UpsertContact(@NotBlank @Size(max = 200) String fullName,
                                @Size(max = 150) String jobTitle,
                                @Email @Size(max = 320) String email,
                                boolean decisionMaker,
                                boolean primary) {
    }

    public record AddPhone(@NotBlank @Size(max = 50) String value, @Size(max = 50) String label, UUID contactId,
                           boolean primary) {
    }

    public enum BulkAction { ASSIGN, SET_STATUS, ARCHIVE, UNARCHIVE, SET_PRIORITY }

    public record BulkUpdate(List<UUID> leadIds, BulkAction action, UUID ownerId, LeadStatus status, Integer priority) {
    }

    public record LeadFilter(String query, LeadStatus status, UUID ownerId, Boolean unassigned, boolean archived,
                             String sort, boolean ascending) {
    }

    /** Applied by the calling module after a call outcome has been recorded. */
    public record CallResult(UUID workspaceId, UUID leadId, UUID userId, Instant calledAt, boolean reachedContact,
                             LeadStatus newStatus, boolean suppress, boolean invalidNumber, String dialedE164,
                             Instant nextContactAt) {
    }
}
