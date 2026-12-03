package com.callforge.pipeline;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class DealCommands {

    private DealCommands() {
    }

    public record CreateDeal(@NotNull UUID leadId, @Nullable UUID stageId, @Valid @NotNull SaveDeal deal) {
    }

    public record SaveDeal(@NotBlank @Size(max = 200) String title, @Nullable @PositiveOrZero BigDecimal value,
                    @Nullable @Size(min = 3, max = 3) String currency,
                    @Nullable @Min(0) @Max(100) Integer probability, @Nullable LocalDate expectedCloseDate,
                    @Nullable UUID ownerId, @Nullable UUID contactId, @Nullable UUID campaignId,
                    @Nullable String notes, @Nullable @PositiveOrZero BigDecimal collectedRevenue) {
    }

    public record MoveDeal(@NotNull UUID stageId, @Nullable Double position, @Nullable @Size(max = 500) String lostReason) {
    }

    public record SaveStage(@Nullable UUID id, @NotBlank @Size(max = 60) String name, @NotNull StageKind kind,
                     @Min(0) @Max(100) int probability) {
    }

    public record SavePipeline(@NotBlank @Size(max = 100) String name, @Valid @NotEmpty @Size(max = 20) List<SaveStage> stages) {
    }
}
