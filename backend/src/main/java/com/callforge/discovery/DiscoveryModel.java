package com.callforge.discovery;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** API models of the discovery module. */
public final class DiscoveryModel {

    private DiscoveryModel() {
    }

    public record SourceView(String id, boolean configured) {
    }

    public record DiscoveryStatus(boolean enabled, List<SourceView> sources, int dailyQuota, int usedToday) {
    }

    public record SearchRequest(@Nullable String source,
                                @Size(max = 200) @Nullable String keywords,
                                @Size(max = 150) @Nullable String industry,
                                @Size(max = 150) @Nullable String city,
                                @Pattern(regexp = "[A-Za-z]{2}") @Nullable String country,
                                @Min(1) @Max(60) @Nullable Integer limit) {
    }

    /** NONE: no website · UNCHECKED · PENDING · UNREACHABLE · OUTDATED (score below 70) · OK. */
    public enum Segment { NONE, UNCHECKED, PENDING, UNREACHABLE, OUTDATED, OK }

    public record WebsiteCheckView(String domain, String url, String status, @Nullable Integer score,
                                   @Nullable Object result, Instant requestedAt, @Nullable Instant checkedAt, Segment segment) {
    }

    public record ResultView(UUID id, String name, @Nullable String category, @Nullable String address, @Nullable String city,
                             @Nullable String country, @Nullable String phone, @Nullable String website,
                             @Nullable UUID existingLeadId, @Nullable UUID importedLeadId, Segment segment,
                             @Nullable WebsiteCheckView websiteCheck) {
    }

    public record SearchSummary(UUID id, String source, Object criteria, int resultCount, UUID userId, Instant createdAt) {
    }

    public record SearchView(SearchSummary search, List<ResultView> results) {
    }

    public record ResultSelection(@NotEmpty @Size(max = 200) List<UUID> resultIds) {
    }

    public record ImportRequest(@NotEmpty @Size(max = 200) List<UUID> resultIds, @Nullable UUID campaignId) {
    }

    public record ImportResult(int imported, int skipped, List<UUID> leadIds) {
    }
}
