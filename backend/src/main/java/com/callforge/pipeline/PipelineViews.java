package com.callforge.pipeline;

import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class PipelineViews {

    private PipelineViews() {
    }

    public record StageView(UUID id, String name, StageKind kind, int probability, int sortOrder) {
    }

    public record PipelineView(UUID id, String name, boolean isDefault, List<StageView> stages) {
    }

    public record StageChangeView(@Nullable UUID fromStageId, UUID toStageId, @Nullable UUID changedBy, Instant changedAt) {
    }

    /** {@code probability} is the deal's own override; {@code effectiveProbability} falls back to the stage's. */
    public record DealView(UUID id, UUID pipelineId, UUID stageId, UUID leadId, String companyName, @Nullable UUID contactId,
                    @Nullable UUID campaignId, @Nullable UUID ownerId, String title, @Nullable BigDecimal value,
                    String currency, @Nullable Integer probability, int effectiveProbability,
                    @Nullable LocalDate expectedCloseDate, DealStatus status, @Nullable Instant wonAt,
                    @Nullable Instant lostAt, @Nullable String lostReason, BigDecimal collectedRevenue,
                    @Nullable String notes, double position, Instant createdAt, Instant updatedAt, long version) {
    }

    public record DealDetails(DealView deal, List<StageChangeView> history) {
    }
}
