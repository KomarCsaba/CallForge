"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { ArrowLeft, Pause, Phone, Play, Settings, UserPlus } from "lucide-react";
import { useLocale, useTranslations } from "next-intl";
import { useState } from "react";
import { Bar, BarChart, CartesianGrid, ResponsiveContainer, Tooltip, XAxis, YAxis } from "recharts";
import { toast } from "sonner";
import { api } from "@/api/client";
import type { CampaignAnalytics, CampaignStatus, CampaignView, QueueStats } from "@/api/types";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Skeleton, StatCard } from "@/components/ui/misc";
import { useCan, useCurrentWorkspace } from "@/features/shared/hooks";
import { Link } from "@/i18n/navigation";
import { cn, formatDuration, formatNumber, formatPercent } from "@/lib/utils";
import { CampaignFormDialog } from "./campaign-form-dialog";
import { CAMPAIGN_TONE } from "./campaign-list";
import { ScriptAssignment } from "./script-assignment";

export function CampaignDetail({ id }: { id: string }) {
  const t = useTranslations("campaigns");
  const ts = useTranslations("campaignStatus");
  const tc = useTranslations("common");
  const queryClient = useQueryClient();
  const can = useCan();
  const [editing, setEditing] = useState(false);

  const campaign = useQuery({ queryKey: ["campaign", id], queryFn: () => api<CampaignView>(`/campaigns/${id}`) });
  const stats = useQuery({ queryKey: ["queue-stats", id], queryFn: () => api<QueueStats>(`/campaigns/${id}/queue/stats`) });
  const analytics = useQuery({ queryKey: ["campaign-analytics", id], queryFn: () => api<CampaignAnalytics>(`/campaigns/${id}/analytics`) });

  const setStatus = useMutation({
    mutationFn: (status: CampaignStatus) => api<CampaignView>(`/campaigns/${id}/status`, { method: "POST", body: { status } }),
    onSuccess: (c) => { queryClient.setQueryData(["campaign", id], c); queryClient.invalidateQueries({ queryKey: ["campaigns"] }); },
    onError: (e) => toast.error((e as Error).message),
  });
  const addNew = useMutation({
    mutationFn: () => api<{ added: number }>(`/campaigns/${id}/queue`, { method: "POST", body: { status: "NEW" } }),
    onSuccess: (r) => { toast.success(`+${r.added}`); queryClient.invalidateQueries({ queryKey: ["queue-stats", id] }); },
    onError: (e) => toast.error((e as Error).message),
  });

  if (campaign.isPending) return <Skeleton className="h-96" />;
  if (!campaign.data) return <p className="text-sm text-muted-foreground">{tc("error")}</p>;
  const c = campaign.data;
  const q = stats.data;

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-3">
          <Button variant="ghost" size="icon" asChild aria-label={tc("back")}><Link href="/campaigns"><ArrowLeft /></Link></Button>
          <div>
            <h1 className="text-xl font-semibold tracking-tight">{c.name}</h1>
            <div className="mt-0.5 flex items-center gap-2 text-sm text-muted-foreground">
              <Badge tone={CAMPAIGN_TONE[c.status]}>{ts(c.status)}</Badge>
              {c.offerName}
            </div>
          </div>
        </div>
        <div className="flex flex-wrap gap-2">
          {can.manageCampaigns ? (
            <>
              {c.status !== "ACTIVE" ? <Button variant="success" onClick={() => setStatus.mutate("ACTIVE")}><Play /> {t("activate")}</Button> : null}
              {c.status === "ACTIVE" ? <Button variant="outline" onClick={() => setStatus.mutate("PAUSED")}><Pause /> {t("pause")}</Button> : null}
              {c.status !== "COMPLETED" ? <Button variant="ghost" onClick={() => setStatus.mutate("COMPLETED")}>{t("complete")}</Button> : null}
              <Button variant="outline" onClick={() => setEditing(true)}><Settings /> {t("settings")}</Button>
            </>
          ) : null}
          {c.status === "ACTIVE" && can.makeCalls ? (
            <Button asChild><Link href="/call"><Phone /> {t("callNow")}</Link></Button>
          ) : null}
        </div>
      </div>

      <Card>
        <CardHeader>
          <CardTitle>{t("queue")}</CardTitle>
          {can.manageCampaigns ? (
            <Button size="sm" variant="outline" onClick={() => addNew.mutate()} disabled={addNew.isPending}>
              <UserPlus /> {t("addAllNew")}
            </Button>
          ) : null}
        </CardHeader>
        <CardContent className="grid grid-cols-2 gap-4 sm:grid-cols-5">
          {([["dueNow", q?.dueNow], ["pending", q?.pending], ["inProgress", q?.inProgress], ["done", q?.done], ["exhausted", q?.exhausted]] as const)
            .map(([key, value]) => (
              <div key={key}>
                <p className="text-xs text-muted-foreground">{t(key)}</p>
                <p className="text-xl font-semibold tabular-nums">{value ?? "–"}</p>
              </div>
            ))}
        </CardContent>
      </Card>

      <ScriptAssignment campaignId={id} readOnly={!can.manageCampaigns} />

      {analytics.data ? <AnalyticsSection a={analytics.data} campaign={c} /> : <Skeleton className="h-64" />}

      <CampaignFormDialog open={editing} onOpenChange={setEditing} campaign={c} />
    </div>
  );
}

function AnalyticsSection({ a, campaign }: { a: CampaignAnalytics; campaign: CampaignView }) {
  const t = useTranslations("campaigns");
  const locale = useLocale();
  const workspace = useCurrentWorkspace();
  const won = a.outcomes.find((o) => o.code === "WON")?.count ?? 0;
  const funnel = [
    { label: t("attempts"), value: a.attempts },
    { label: t("contacts"), value: a.contacts },
    { label: t("positive"), value: a.positive },
    { label: locale === "hu" ? "Megnyert üzletek" : "Deals won", value: won },
  ];
  const wonValue = campaign.offerValue != null ? won * campaign.offerValue : null;

  return (
    <>
      <div className="grid gap-3 sm:grid-cols-2 xl:grid-cols-4">
        <StatCard label={t("contactRate")} value={formatPercent(a.contactRate, locale)}
                  hint={`${a.contacts} / ${a.attempts}`} />
        <StatCard label={t("positiveRate")} value={formatPercent(a.positiveRate, locale)} hint={`${a.positive} / ${a.attempts}`} />
        <StatCard label={t("conversion")} value={formatPercent(a.leadConversionRate, locale)}
                  hint={`${a.positive} / ${a.uniqueLeads} ${t("uniqueLeads").toLowerCase()}`} />
        <StatCard label={t("callsPerHour")} value={formatNumber(a.callsPerHour, locale, 1)}
                  hint={`${t("talkTime")}: ${formatDuration(a.talkSeconds)}`} />
      </div>

      <div className="grid gap-4 lg:grid-cols-2">
        <Card>
          <CardHeader><CardTitle>{t("funnel")}</CardTitle></CardHeader>
          <CardContent className="space-y-2.5">
            {funnel.map((step) => {
              const ratio = a.attempts ? step.value / a.attempts : 0;
              return (
                <div key={step.label}>
                  <div className="mb-1 flex justify-between text-sm">
                    <span>{step.label}</span>
                    <span className="tabular-nums text-muted-foreground">
                      {formatNumber(step.value, locale)} · {formatPercent(ratio, locale)}
                    </span>
                  </div>
                  <div className="h-6 rounded bg-muted">
                    <div className="h-6 rounded bg-primary/80" style={{ width: `${Math.max(ratio * 100, step.value ? 1 : 0)}%` }} />
                  </div>
                </div>
              );
            })}
            {wonValue !== null && workspace ? (
              <p className="pt-2 text-sm text-muted-foreground">
                {new Intl.NumberFormat(locale === "hu" ? "hu-HU" : "en-US", { style: "currency", currency: workspace.currency, maximumFractionDigits: 0 }).format(wonValue)}
                {a.attempts ? ` · ${new Intl.NumberFormat(locale === "hu" ? "hu-HU" : "en-US", { style: "currency", currency: workspace.currency, maximumFractionDigits: 0 }).format(wonValue / a.attempts)} / ${t("attempts").toLowerCase()}` : ""}
              </p>
            ) : null}
          </CardContent>
        </Card>

        <Card>
          <CardHeader><CardTitle>{t("outcomes")}</CardTitle></CardHeader>
          <CardContent className="h-72">
            <ResponsiveContainer width="100%" height="100%">
              <BarChart layout="vertical" data={a.outcomes.map((o) => ({ name: locale === "hu" ? o.labelHu : o.labelEn, count: o.count }))}
                        margin={{ left: 0, right: 12 }}>
                <CartesianGrid horizontal={false} stroke="var(--border)" />
                <XAxis type="number" allowDecimals={false} tick={{ fontSize: 11, fill: "var(--muted-foreground)" }} axisLine={false} tickLine={false} />
                <YAxis type="category" dataKey="name" width={150} tick={{ fontSize: 11, fill: "var(--foreground)" }} axisLine={false} tickLine={false} />
                <Tooltip cursor={{ fill: "var(--muted)" }}
                         contentStyle={{ background: "var(--card)", border: "1px solid var(--border)", borderRadius: 6, fontSize: 12 }} />
                <Bar dataKey="count" fill="var(--primary)" radius={[0, 3, 3, 0]} maxBarSize={16} />
              </BarChart>
            </ResponsiveContainer>
          </CardContent>
        </Card>
      </div>

      <Heatmap cells={a.heatmap} />
    </>
  );
}

const HOURS = Array.from({ length: 13 }, (_, i) => i + 7); // 07–19

function Heatmap({ cells }: { cells: CampaignAnalytics["heatmap"] }) {
  const t = useTranslations("campaigns");
  const locale = useLocale();
  const days = Array.from({ length: 7 }, (_, i) =>
    new Intl.DateTimeFormat(locale === "hu" ? "hu-HU" : "en-GB", { weekday: "short" })
      .format(new Date(2024, 0, 1 + i))); // 2024-01-01 is a Monday
  const byKey = new Map(cells.map((c) => [`${c.dayOfWeek}-${c.hour}`, c]));

  return (
    <Card>
      <CardHeader>
        <CardTitle>{t("heatmap")}</CardTitle>
        <span className="flex items-center gap-1.5 text-xs text-muted-foreground">
          {t("heatLow")}
          {[0.1, 0.3, 0.5, 0.7, 0.9].map((o) => <span key={o} className="size-3 rounded-sm bg-success" style={{ opacity: o }} />)}
          {t("heatHigh")}
        </span>
      </CardHeader>
      <CardContent className="overflow-x-auto">
        <table className="text-xs" aria-label={t("heatmap")}>
          <thead>
            <tr>
              <th />
              {HOURS.map((h) => <th key={h} className="px-0.5 pb-1 font-normal text-muted-foreground">{h}</th>)}
            </tr>
          </thead>
          <tbody>
            {days.map((day, d) => (
              <tr key={day}>
                <th className="pr-2 text-left font-normal text-muted-foreground">{day}</th>
                {HOURS.map((h) => {
                  const cell = byKey.get(`${d + 1}-${h}`);
                  const rate = cell && cell.attempts ? cell.contacts / cell.attempts : 0;
                  const label = cell ? `${day} ${h}:00 – ${cell.contacts}/${cell.attempts} (${formatPercent(rate, locale)})` : `${day} ${h}:00 – 0`;
                  return (
                    <td key={h} className="p-0.5">
                      <div title={label} aria-label={label}
                           className={cn("size-7 rounded-sm", cell ? "bg-success" : "bg-muted")}
                           style={cell ? { opacity: 0.15 + rate * 0.85 } : undefined} />
                    </td>
                  );
                })}
              </tr>
            ))}
          </tbody>
        </table>
      </CardContent>
    </Card>
  );
}
