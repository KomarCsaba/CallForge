package com.callforge.campaign;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

public record CampaignView(UUID id, String name, String description, String offerName, BigDecimal offerValue,
                           CampaignStatus status, Integer callGoal, Integer dailyCallGoal, BigDecimal revenueGoal,
                           int maxAttempts, int retryDelayBusinessDays, Set<UUID> memberIds, Instant createdAt) {

    /** An empty member list means every rep of the workspace may call in the campaign. */
    public boolean allows(UUID userId) {
        return memberIds.isEmpty() || memberIds.contains(userId);
    }
}
