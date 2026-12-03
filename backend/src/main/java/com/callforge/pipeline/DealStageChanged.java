package com.callforge.pipeline;

import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.util.UUID;

/** Published whenever a deal enters a stage (including its first one and closing as won or lost). */
public record DealStageChanged(UUID workspaceId, UUID changeId, UUID dealId, UUID leadId, @Nullable UUID fromStageId,
                               UUID toStageId, DealStatus status, @Nullable UUID ownerId, @Nullable BigDecimal value,
                               @Nullable UUID actorId) {
}
