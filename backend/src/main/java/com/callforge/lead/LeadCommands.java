package com.callforge.lead;

import org.jspecify.annotations.Nullable;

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
                             @Size(max = 150) @Nullable String industry,
                             @Nullable CompanySize size,
                             @Size(max = 500) @Nullable String website,
                             @Size(max = 150) @Nullable String city,
                             @Size(max = 2) @Nullable String country,
                             @Size(max = 300) @Nullable String addressLine,
                             @Size(max = 200) @Nullable String contactName,
                             @Size(max = 150) @Nullable String jobTitle,
                             @Email @Size(max = 320) @Nullable String email,
                             @Size(max = 50) @Nullable String phone,
                             @Size(max = 150) @Nullable String source,
                             @Min(0) @Max(3) @Nullable Integer priority,
                             @PositiveOrZero @Nullable BigDecimal estimatedValue,
                             @Nullable UUID ownerId,
                             @Nullable String notes) {
    }

    public record UpdateLead(@NotBlank @Size(max = 300) String companyName,
                             @Size(max = 150) @Nullable String industry,
                             @Nullable CompanySize size,
                             @Size(max = 500) @Nullable String website,
                             @Size(max = 150) @Nullable String city,
                             @Size(max = 2) @Nullable String country,
                             @Size(max = 300) @Nullable String addressLine,
                             @Nullable LeadStatus status,
                             @Min(0) @Max(3) int priority,
                             @PositiveOrZero @Nullable BigDecimal estimatedValue,
                             @Size(max = 150) @Nullable String source,
                             @Nullable UUID ownerId,
                             boolean doNotContact,
                             @Nullable String notes,
                             @Nullable Instant nextContactAt) {
    }

    public record UpsertContact(@NotBlank @Size(max = 200) String fullName,
                                @Size(max = 150) @Nullable String jobTitle,
                                @Email @Size(max = 320) @Nullable String email,
                                boolean decisionMaker,
                                boolean primary) {
    }

    public record AddPhone(@NotBlank @Size(max = 50) String value, @Size(max = 50) @Nullable String label, @Nullable UUID contactId,
                           boolean primary) {
    }

    public enum BulkAction { ASSIGN, SET_STATUS, ARCHIVE, UNARCHIVE, SET_PRIORITY }

    public record BulkUpdate(List<UUID> leadIds, BulkAction action, @Nullable UUID ownerId, @Nullable LeadStatus status, @Nullable Integer priority) {
    }

    public record LeadFilter(@Nullable String query, @Nullable LeadStatus status, @Nullable UUID ownerId, @Nullable Boolean unassigned, boolean archived,
                             @Nullable String sort, boolean ascending) {
    }

    /** Applied by the calling module after a call outcome has been recorded. */
    public record CallResult(UUID workspaceId, UUID leadId, UUID userId, Instant calledAt, boolean reachedContact,
                             @Nullable LeadStatus newStatus, boolean suppress, boolean invalidNumber, @Nullable String dialedE164,
                             @Nullable Instant nextContactAt) {
    }
}
