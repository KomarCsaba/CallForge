package com.callforge.campaign;

import org.jspecify.annotations.Nullable;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.Set;
import java.util.UUID;

public record CampaignCommand(@NotBlank @Size(max = 200) String name,
                              @Nullable String description,
                              @Size(max = 200) @Nullable String offerName,
                              @PositiveOrZero @Nullable BigDecimal offerValue,
                              @PositiveOrZero @Nullable Integer callGoal,
                              @PositiveOrZero @Nullable Integer dailyCallGoal,
                              @PositiveOrZero @Nullable BigDecimal revenueGoal,
                              @Min(1) @Max(20) @Nullable Integer maxAttempts,
                              @Min(0) @Max(60) @Nullable Integer retryDelayBusinessDays,
                              @Nullable Set<UUID> memberIds) {
}
