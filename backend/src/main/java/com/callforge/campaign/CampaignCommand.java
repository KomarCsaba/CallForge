package com.callforge.campaign;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.Set;
import java.util.UUID;

public record CampaignCommand(@NotBlank @Size(max = 200) String name,
                              String description,
                              @Size(max = 200) String offerName,
                              @PositiveOrZero BigDecimal offerValue,
                              @PositiveOrZero Integer callGoal,
                              @PositiveOrZero Integer dailyCallGoal,
                              @PositiveOrZero BigDecimal revenueGoal,
                              @Min(1) @Max(20) Integer maxAttempts,
                              @Min(0) @Max(60) Integer retryDelayBusinessDays,
                              Set<UUID> memberIds) {
}
