"use client";

import { useQuery } from "@tanstack/react-query";
import { Phone } from "lucide-react";
import { useLocale, useTranslations } from "next-intl";
import { Bar, BarChart, CartesianGrid, Legend, ResponsiveContainer, Tooltip, XAxis, YAxis } from "recharts";
import { api } from "@/api/client";
import type { Dashboard } from "@/api/types";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { PageHeader, Progress, Skeleton, StatCard } from "@/components/ui/misc";
import { useCan } from "@/features/shared/hooks";
import { Link } from "@/i18n/navigation";
import { formatDuration, formatNumber, formatPercent, relativeChange } from "@/lib/utils";
import { useWorkspaceStore } from "@/stores/workspace";

export function DashboardView() {
  const t = useTranslations("dashboard");
  const locale = useLocale();
  const ws = useWorkspaceStore((s) => s.workspaceId);
  const can = useCan();
  const { data, isPending } = useQuery({
    queryKey: ["dashboard", ws],
    queryFn: () => api<Dashboard>("/analytics/dashboard"),
    enabled: !!ws,
    refetchInterval: 60_000,
  });

  if (isPending || !data) {
    return (
      <div className="space-y-4">
        <PageHeader title={t("title")} />
        <div className="grid gap-3 sm:grid-cols-2 xl:grid-cols-4">
          {Array.from({ length: 4 }, (_, i) => <Skeleton key={i} className="h-24" />)}
        </div>
        <Skeleton className="h-72" />
      </div>
    );
  }

  const change = relativeChange(data.month.calls, data.previousMonthToDate.calls);
  const monthContactRate = data.month.calls ? data.month.contacts / data.month.calls : 0;
  const dayLabel = (iso: string) =>
    new Intl.DateTimeFormat(locale === "hu" ? "hu-HU" : "en-GB", { month: "short", day: "numeric" })
      .format(new Date(`${iso}T12:00:00`));

  return (
    <div className="space-y-5">
      <PageHeader title={t("title")}>
        {can.makeCalls ? (
          <Button asChild><Link href="/call"><Phone /> {t("startCalling")}</Link></Button>
        ) : null}
      </PageHeader>

      <div className="grid gap-3 sm:grid-cols-2 xl:grid-cols-4">
        <Card>
          <CardContent>
            <p className="text-xs font-medium text-muted-foreground">{t("myGoal")}</p>
            {data.myDailyGoal ? (
              <>
                <p className="mt-1.5 text-2xl font-semibold tabular-nums">
                  {t("goalProgress", { done: data.myCallsToday, goal: data.myDailyGoal })}
                </p>
                <Progress className="mt-3" value={data.myCallsToday / data.myDailyGoal} />
              </>
            ) : (
              <>
                <p className="mt-1.5 text-2xl font-semibold tabular-nums">{data.myCallsToday}</p>
                <p className="mt-1 text-xs text-muted-foreground">{t("noGoal")}</p>
              </>
            )}
          </CardContent>
        </Card>
        <StatCard label={t("callsMonth")} value={formatNumber(data.month.calls, locale)}
                  hint={change === null ? undefined : t("vsPrevMonth", {
                    change: `${change >= 0 ? "+" : ""}${formatPercent(change, locale)}`,
                  })}
                  tone={change === null ? undefined : change >= 0 ? "positive" : "negative"} />
        <StatCard label={t("contactRate")} value={formatPercent(monthContactRate, locale)}
                  hint={`${formatNumber(data.month.contacts, locale)} / ${formatNumber(data.month.calls, locale)}`} />
        <StatCard label={t("positive")} value={formatNumber(data.month.positive, locale)}
                  hint={`${t("callsToday")}: ${data.today.calls} · ${t("callsWeek")}: ${data.week.calls}`} />
      </div>

      <div className="grid gap-3 sm:grid-cols-3">
        <Link href="/campaigns"><StatCard label={t("activeCampaigns")} value={data.activeCampaigns} /></Link>
        <Link href="/tasks"><StatCard label={t("dueToday")} value={data.tasksToday} /></Link>
        <Link href="/tasks">
          <StatCard label={t("overdue")} value={data.overdueTasks} tone={data.overdueTasks > 0 ? "negative" : undefined}
                    hint={data.overdueTasks > 0 ? "!" : undefined} />
        </Link>
      </div>

      <Card>
        <CardHeader><CardTitle>{t("dailyActivity")}</CardTitle></CardHeader>
        <CardContent className="h-72">
          <ResponsiveContainer width="100%" height="100%">
            <BarChart data={data.daily} margin={{ left: -20, right: 4, top: 4 }}>
              <CartesianGrid vertical={false} stroke="var(--border)" />
              <XAxis dataKey="date" tickFormatter={dayLabel} tick={{ fontSize: 11, fill: "var(--muted-foreground)" }}
                     tickLine={false} axisLine={false} minTickGap={16} />
              <YAxis allowDecimals={false} tick={{ fontSize: 11, fill: "var(--muted-foreground)" }} tickLine={false} axisLine={false} />
              <Tooltip labelFormatter={(v) => dayLabel(String(v))} cursor={{ fill: "var(--muted)" }}
                       contentStyle={{ background: "var(--card)", border: "1px solid var(--border)", borderRadius: 6, fontSize: 12 }} />
              <Legend wrapperStyle={{ fontSize: 12 }} />
              <Bar dataKey="calls" name={t("calls")} fill="var(--primary)" radius={[3, 3, 0, 0]} maxBarSize={22} />
              <Bar dataKey="contacts" name={t("contacts")} fill="var(--success)" radius={[3, 3, 0, 0]} maxBarSize={22} />
            </BarChart>
          </ResponsiveContainer>
        </CardContent>
      </Card>

      {can.viewTeam && data.leaderboard.length > 0 ? (
        <Card>
          <CardHeader><CardTitle>{t("leaderboard")}</CardTitle></CardHeader>
          <CardContent className="overflow-x-auto p-0">
            <table className="w-full text-sm">
              <thead className="text-left text-xs text-muted-foreground">
                <tr className="border-b">
                  <th className="px-4 py-2 font-medium">{t("rep")}</th>
                  <th className="px-4 py-2 text-right font-medium">{t("calls")}</th>
                  <th className="px-4 py-2 text-right font-medium">{t("contacts")}</th>
                  <th className="px-4 py-2 text-right font-medium">%</th>
                  <th className="px-4 py-2 text-right font-medium">{t("positive")}</th>
                  <th className="px-4 py-2 text-right font-medium">⏱</th>
                </tr>
              </thead>
              <tbody>
                {data.leaderboard.map((r) => (
                  <tr key={r.userId} className="border-b last:border-0">
                    <td className="px-4 py-2">{r.fullName}</td>
                    <td className="px-4 py-2 text-right tabular-nums">{r.calls}</td>
                    <td className="px-4 py-2 text-right tabular-nums">{r.contacts}</td>
                    <td className="px-4 py-2 text-right tabular-nums">{formatPercent(r.calls ? r.contacts / r.calls : 0, locale)}</td>
                    <td className="px-4 py-2 text-right tabular-nums">{r.positive}</td>
                    <td className="px-4 py-2 text-right tabular-nums">{formatDuration(r.talkSeconds)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </CardContent>
        </Card>
      ) : null}
    </div>
  );
}
