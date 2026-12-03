package com.callforge.campaign;

import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

public record CampaignView(UUID id, String name, @Nullable String description, @Nullable String offerName, @Nullable BigDecimal offerValue,
                           CampaignStatus status, @Nullable Integer callGoal, @Nullable Integer dailyCallGoal, @Nullable BigDecimal revenueGoal,
                           int maxAttempts, int retryDelayBusinessDays, Set<UUID> memberIds, Instant createdAt) {

    /** An empty member list means every rep of the workspace may call in the campaign. */
    public boolean allows(UUID userId) {
        return memberIds.isEmpty() || memberIds.contains(userId);
    }
}
