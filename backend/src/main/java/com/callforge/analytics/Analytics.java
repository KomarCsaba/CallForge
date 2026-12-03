package com.callforge.analytics;

import com.callforge.analytics.AnalyticsViews.CampaignAnalytics;
import com.callforge.analytics.AnalyticsViews.Dashboard;
import com.callforge.analytics.AnalyticsViews.DayPoint;
import com.callforge.analytics.AnalyticsViews.HeatCell;
import com.callforge.analytics.AnalyticsViews.OutcomeCount;
import com.callforge.analytics.AnalyticsViews.PeriodCounts;
import com.callforge.analytics.AnalyticsViews.RepStats;
import com.callforge.campaign.Campaigns;
import com.callforge.workspace.MemberSummary;
import com.callforge.workspace.Permission;
import com.callforge.workspace.WorkspaceAccess;
import com.callforge.workspace.Workspaces;
import org.jooq.DSLContext;
import org.jooq.Record;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import java.util.stream.Collectors;

/**
 * Reporting queries. Day boundaries follow the workspace's time zone; "contact" means the call
 * outcome has reached_contact = true, "positive" means positive = true.
 */
@Service
@Transactional(readOnly = true)
public class Analytics {

    private final DSLContext dsl;
    private final Workspaces workspaces;
    private final Campaigns campaigns;

    Analytics(DSLContext dsl, Workspaces workspaces, Campaigns campaigns) {
        this.dsl = dsl;
        this.workspaces = workspaces;
        this.campaigns = campaigns;
    }

    public Dashboard dashboard(WorkspaceAccess access) {
        access.require(Permission.VIEW_DATA);
        boolean team = access.can(Permission.VIEW_TEAM_STATS);
        UUID userFilter = team ? null : access.userId();
        ZoneId zone = ZoneId.of(access.timezone());
        LocalDate today = LocalDate.now(zone);
        Instant startToday = start(today, zone);
        Instant startWeek = start(today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)), zone);
        Instant startMonth = start(today.withDayOfMonth(1), zone);
        Instant now = Instant.now();
        LocalDate prevMonthStart = today.withDayOfMonth(1).minusMonths(1);
        LocalDate prevSameDay = prevMonthStart.plusDays(Math.min(today.getDayOfMonth(), prevMonthStart.lengthOfMonth()) - 1);
        Instant prevFrom = start(prevMonthStart, zone);
        Instant prevTo = start(prevSameDay.plusDays(1), zone);

        long myCallsToday = counts(access.workspaceId(), access.userId(), null, startToday, now).calls();
        Integer myGoal = workspaces.members(access.workspaceId()).stream()
                .filter(m -> m.userId().equals(access.userId())).findFirst()
                .map(MemberSummary::dailyCallGoal).orElse(null);

        long activeCampaigns = dsl.fetchCount(dsl.selectOne().from("campaigns")
                .where("workspace_id = {0} and status = 'ACTIVE'", access.workspaceId()));
        long overdue = dsl.fetchCount(dsl.selectOne().from("tasks")
                .where("workspace_id = {0} and assigned_to = {1} and completed_at is null and due_at < {2}",
                        access.workspaceId(), access.userId(), OffsetDateTime.ofInstant(startToday, zone)));
        long dueToday = dsl.fetchCount(dsl.selectOne().from("tasks")
                .where("workspace_id = {0} and assigned_to = {1} and completed_at is null and due_at >= {2} and due_at < {3}",
                        access.workspaceId(), access.userId(), OffsetDateTime.ofInstant(startToday, zone),
                        OffsetDateTime.ofInstant(start(today.plusDays(1), zone), zone)));

        return new Dashboard(
                counts(access.workspaceId(), userFilter, null, startToday, now),
                counts(access.workspaceId(), userFilter, null, startWeek, now),
                counts(access.workspaceId(), userFilter, null, startMonth, now),
                counts(access.workspaceId(), userFilter, null, prevFrom, prevTo),
                myCallsToday, myGoal, activeCampaigns, overdue, dueToday,
                daily(access.workspaceId(), userFilter, null, today.minusDays(29), today, zone),
                reps(access.workspaceId(), userFilter, null, startWeek, now));
    }

    public CampaignAnalytics campaign(WorkspaceAccess access, UUID campaignId, LocalDate from, LocalDate to) {
        access.require(Permission.VIEW_DATA);
        campaigns.get(access, campaignId);
        UUID userFilter = access.can(Permission.VIEW_TEAM_STATS) ? null : access.userId();
        ZoneId zone = ZoneId.of(access.timezone());
        LocalDate end = to != null ? to : LocalDate.now(zone);
        LocalDate begin = from != null ? from : end.minusDays(29);
        Instant fromI = start(begin, zone), toI = start(end.plusDays(1), zone);

        Record totals = dsl.resultQuery("""
                        select count(*) as attempts,
                               count(distinct c.lead_id) as unique_leads,
                               count(*) filter (where o.reached_contact) as contacts,
                               count(*) filter (where o.positive) as positive,
                               coalesce(sum(c.duration_seconds), 0) as talk_seconds
                          from calls c join call_outcomes o on o.id = c.outcome_id
                         where c.workspace_id = {0} and c.campaign_id = {1} and c.started_at >= {2} and c.started_at < {3}
                           and ({4}::uuid is null or c.user_id = {4}::uuid)
                        """, access.workspaceId(), campaignId, odt(fromI), odt(toI), userFilter)
                .fetchOne();
        long attempts = totals.get("attempts", Long.class);
        long uniqueLeads = totals.get("unique_leads", Long.class);
        long contacts = totals.get("contacts", Long.class);
        long positive = totals.get("positive", Long.class);
        long talk = totals.get("talk_seconds", Long.class);

        // Calls per hour of active session time (sessions shorter than a minute are ignored).
        Double sessionHours = dsl.resultQuery("""
                        select sum(extract(epoch from (coalesce(s.ended_at, last_call.at) - s.started_at))) / 3600.0
                          from call_sessions s
                          cross join lateral (select max(coalesce(c.ended_at, c.started_at)) as at
                                                from calls c where c.session_id = s.id) last_call
                         where s.workspace_id = {0} and s.campaign_id = {1} and s.started_at >= {2} and s.started_at < {3}
                           and ({4}::uuid is null or s.user_id = {4}::uuid)
                           and coalesce(s.ended_at, last_call.at) > s.started_at + interval '1 minute'
                        """, access.workspaceId(), campaignId, odt(fromI), odt(toI), userFilter)
                .fetchOne(0, Double.class);
        double callsPerHour = sessionHours == null || sessionHours <= 0 ? 0 : attempts / sessionHours;

        List<OutcomeCount> outcomes = dsl.resultQuery("""
                        select o.code, o.label_hu, o.label_en, o.reached_contact, o.positive, count(c.id) as n
                          from call_outcomes o
                          left join calls c on c.outcome_id = o.id and c.campaign_id = {1}
                                and c.started_at >= {2} and c.started_at < {3}
                                and ({4}::uuid is null or c.user_id = {4}::uuid)
                         where o.workspace_id = {0}
                         group by o.id order by o.sort_order
                        """, access.workspaceId(), campaignId, odt(fromI), odt(toI), userFilter)
                .fetch(r -> new OutcomeCount(r.get("code", String.class), r.get("label_hu", String.class),
                        r.get("label_en", String.class), r.get("n", Long.class),
                        r.get("reached_contact", Boolean.class), r.get("positive", Boolean.class)));

        List<HeatCell> heatmap = dsl.resultQuery("""
                        select extract(isodow from c.started_at at time zone {5})::int as dow,
                               extract(hour from c.started_at at time zone {5})::int as hour,
                               count(*) as attempts,
                               count(*) filter (where o.reached_contact) as contacts
                          from calls c join call_outcomes o on o.id = c.outcome_id
                         where c.workspace_id = {0} and c.campaign_id = {1} and c.started_at >= {2} and c.started_at < {3}
                           and ({4}::uuid is null or c.user_id = {4}::uuid)
                         group by 1, 2 order by 1, 2
                        """, access.workspaceId(), campaignId, odt(fromI), odt(toI), userFilter, zone.getId())
                .fetch(r -> new HeatCell(r.get("dow", Integer.class), r.get("hour", Integer.class),
                        r.get("attempts", Long.class), r.get("contacts", Long.class)));

        return new CampaignAnalytics(campaignId, attempts, uniqueLeads, contacts, positive,
                ratio(contacts, attempts), ratio(positive, attempts), ratio(positive, uniqueLeads), callsPerHour, talk,
                outcomes, heatmap, daily(access.workspaceId(), userFilter, campaignId, begin, end, zone),
                reps(access.workspaceId(), userFilter, campaignId, fromI, toI));
    }

    // ------------------------------------------------------------------ building blocks

    private PeriodCounts counts(UUID ws, UUID user, UUID campaign, Instant from, Instant to) {
        Record r = dsl.resultQuery("""
                        select count(*) as calls,
                               count(*) filter (where o.reached_contact) as contacts,
                               count(*) filter (where o.positive) as positive
                          from calls c join call_outcomes o on o.id = c.outcome_id
                         where c.workspace_id = {0} and c.started_at >= {1} and c.started_at < {2}
                           and ({3}::uuid is null or c.user_id = {3}::uuid)
                           and ({4}::uuid is null or c.campaign_id = {4}::uuid)
                        """, ws, odt(from), odt(to), user, campaign)
                .fetchOne();
        return new PeriodCounts(r.get("calls", Long.class), r.get("contacts", Long.class), r.get("positive", Long.class));
    }

    /** One row per day, including days without calls (generate_series). */
    private List<DayPoint> daily(UUID ws, UUID user, UUID campaign, LocalDate from, LocalDate to, ZoneId zone) {
        return dsl.resultQuery("""
                        select d::date as day,
                               count(c.id) as calls,
                               count(c.id) filter (where o.reached_contact) as contacts,
                               count(c.id) filter (where o.positive) as positive
                          from generate_series({0}::date, {1}::date, interval '1 day') d
                          left join calls c on c.workspace_id = {2} and c.outcome_id is not null
                                and (c.started_at at time zone {3})::date = d::date
                                and ({4}::uuid is null or c.user_id = {4}::uuid)
                                and ({5}::uuid is null or c.campaign_id = {5}::uuid)
                          left join call_outcomes o on o.id = c.outcome_id
                         group by d order by d
                        """, from, to, ws, zone.getId(), user, campaign)
                .fetch(r -> new DayPoint(r.get("day", LocalDate.class), r.get("calls", Long.class),
                        r.get("contacts", Long.class), r.get("positive", Long.class)));
    }

    private List<RepStats> reps(UUID ws, UUID user, UUID campaign, Instant from, Instant to) {
        Map<UUID, String> names = workspaces.members(ws).stream()
                .collect(Collectors.toMap(MemberSummary::userId, MemberSummary::fullName, (a, b) -> a));
        return dsl.resultQuery("""
                        select c.user_id, count(*) as calls,
                               count(*) filter (where o.reached_contact) as contacts,
                               count(*) filter (where o.positive) as positive,
                               coalesce(sum(c.duration_seconds), 0) as talk
                          from calls c join call_outcomes o on o.id = c.outcome_id
                         where c.workspace_id = {0} and c.started_at >= {1} and c.started_at < {2}
                           and ({3}::uuid is null or c.user_id = {3}::uuid)
                           and ({4}::uuid is null or c.campaign_id = {4}::uuid)
                         group by c.user_id order by calls desc
                        """, ws, odt(from), odt(to), user, campaign)
                .fetch(r -> {
                    UUID id = r.get("user_id", UUID.class);
                    return new RepStats(id, names.getOrDefault(id, "—"), r.get("calls", Long.class),
                            r.get("contacts", Long.class), r.get("positive", Long.class), r.get("talk", Long.class));
                });
    }

    private static Instant start(LocalDate date, ZoneId zone) {
        return date.atStartOfDay(zone).toInstant();
    }

    private static OffsetDateTime odt(Instant i) {
        return OffsetDateTime.ofInstant(i, java.time.ZoneOffset.UTC);
    }

    private static double ratio(long a, long b) {
        return b == 0 ? 0 : (double) a / b;
    }

}
