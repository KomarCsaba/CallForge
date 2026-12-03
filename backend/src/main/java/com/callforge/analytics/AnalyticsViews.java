package com.callforge.analytics;

import org.jspecify.annotations.Nullable;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class AnalyticsViews {

    private AnalyticsViews() {
    }

    public record DayPoint(LocalDate date, long calls, long contacts, long positive) {
    }

    public record RepStats(UUID userId, String fullName, long calls, long contacts, long positive, long talkSeconds) {
    }

    public record PeriodCounts(long calls, long contacts, long positive) {
        public double contactRate() { return calls == 0 ? 0 : (double) contacts / calls; }
    }

    public record Dashboard(PeriodCounts today, PeriodCounts week, PeriodCounts month, PeriodCounts previousMonthToDate,
                            long myCallsToday, @Nullable Integer myDailyGoal, long activeCampaigns, long overdueTasks,
                            long tasksToday, List<DayPoint> daily, List<RepStats> leaderboard) {
    }

    public record OutcomeCount(String code, String labelHu, String labelEn, long count, boolean reachedContact,
                               boolean positive) {
    }

    public record HeatCell(int dayOfWeek, int hour, long attempts, long contacts) {
    }

    /**
     * attempts: every logged call; uniqueLeads: distinct leads dialled; contacts: calls whose outcome
     * reached a person; positive: calls with a positive outcome. Rates use attempts as denominator,
     * except leadConversionRate which uses uniqueLeads.
     */
    public record CampaignAnalytics(UUID campaignId, long attempts, long uniqueLeads, long contacts, long positive,
                                    double contactRate, double positiveRate, double leadConversionRate,
                                    double callsPerHour, long talkSeconds, List<OutcomeCount> outcomes,
                                    List<HeatCell> heatmap, List<DayPoint> daily, List<RepStats> reps) {
    }
}
