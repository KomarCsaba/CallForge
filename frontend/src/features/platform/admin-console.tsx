"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { ShieldAlert } from "lucide-react";
import { useLocale, useTranslations } from "next-intl";
import { useState } from "react";
import { toast } from "sonner";
import { api, ApiError } from "@/api/client";
import {
  FEATURE_KEYS, TICKET_CATEGORIES, TICKET_STATUSES,
  type FeatureFlag, type FeatureKey, type PlatformHealth, type PlatformOperatorLog, type PlatformOverview,
  type PlatformUserPage, type PlatformWorkspaceDetails, type PlatformWorkspacePage, type SupportTicket,
  type SupportTicketPage, type TicketCategory, type TicketStatus,
} from "@/api/types";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Dialog, DialogContent } from "@/components/ui/dialog";
import { Field, Input, Select, Textarea } from "@/components/ui/input";
import { EmptyState, PageHeader, Skeleton, StatCard } from "@/components/ui/misc";
import { useMe } from "@/features/shared/hooks";
import { formatDate, formatDateTime, formatNumber } from "@/lib/utils";

const TABS = ["overview", "workspaces", "users", "features", "tickets", "log"] as const;
type Tab = (typeof TABS)[number];

const onError = (e: unknown) => toast.error((e as Error).message);
const platform = <T,>(path: string, init?: Parameters<typeof api>[1]) => api<T>(`/platform${path}`, { workspace: false, ...init });

export function AdminConsole() {
  const t = useTranslations("admin");
  const { data: me } = useMe();
  const [tab, setTab] = useState<Tab>("overview");
  // A cheap request that tells whether the console is available (404 for non-operators, 403 without 2FA).
  const probe = useQuery({ queryKey: ["platform", "health"], queryFn: () => platform<PlatformHealth>("/health"), retry: false });

  const blocked = me && !me.platformOperator ? t("notOperator")
    : probe.error instanceof ApiError && probe.error.code === "operator-2fa-required" ? t("needs2fa") : null;
  if (blocked) {
    return (
      <div className="space-y-5">
        <PageHeader title={t("title")} />
        <Card><EmptyState icon={<ShieldAlert />} title={blocked} /></Card>
      </div>
    );
  }

  return (
    <div className="space-y-5">
      <PageHeader title={t("title")} />
      <p className="text-sm text-muted-foreground">{t("intro")}</p>
      <div role="tablist" aria-label={t("title")} className="flex flex-wrap gap-1 border-b">
        {TABS.map((key) => (
          <button key={key} role="tab" type="button" aria-selected={tab === key} onClick={() => setTab(key)}
            className={`-mb-px border-b-2 px-3 py-2 text-sm ${tab === key ? "border-primary font-medium text-foreground" : "border-transparent text-muted-foreground hover:text-foreground"}`}>
            {t(`tabs.${key}`)}
          </button>
        ))}
      </div>
      <div role="tabpanel">
        {tab === "overview" ? <Overview /> : tab === "workspaces" ? <Workspaces /> : tab === "users" ? <Users />
          : tab === "features" ? <Features /> : tab === "tickets" ? <Tickets /> : <OperatorLog />}
      </div>
    </div>
  );
}

// ---------------------------------------------------------------------------- overview & health

function uptime(iso: string): string {
  const m = /PT(?:(\d+)H)?(?:(\d+)M)?(?:([\d.]+)S)?/.exec(iso);
  if (!m) return iso;
  const hours = Number(m[1] ?? 0);
  const minutes = Number(m[2] ?? 0);
  return hours >= 24 ? `${Math.floor(hours / 24)}d ${hours % 24}h` : `${hours}h ${minutes}m`;
}

function Overview() {
  const t = useTranslations("admin");
  const locale = useLocale();
  const overview = useQuery({ queryKey: ["platform", "overview"], queryFn: () => platform<PlatformOverview>("/overview") });
  const health = useQuery({
    queryKey: ["platform", "health"], queryFn: () => platform<PlatformHealth>("/health"), refetchInterval: 15_000,
  });
  const o = overview.data;
  const h = health.data;
  const n = (v: number) => formatNumber(v, locale);
  return (
    <div className="space-y-5">
      {o ? (
        <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
          <StatCard label={t("stats.workspaces")} value={n(o.workspaces)}
            hint={t("stats.workspacesHint", { active: o.activeWorkspaces30d, suspended: o.suspendedWorkspaces })} />
          <StatCard label={t("stats.users")} value={n(o.users)}
            hint={t("stats.usersHint", { signups: o.signups30d, disabled: o.disabledUsers })} />
          <StatCard label={t("stats.calls")} value={n(o.callsToday)} hint={t("stats.callsHint", { calls: n(o.calls30d) })} />
          <StatCard label={t("stats.tickets")} value={n(o.openTickets)} hint={t("stats.leads", { leads: n(o.leads) })} />
        </div>
      ) : <Skeleton className="h-24" />}
      {o ? <DailyBars title={t("callsByDay")} data={o.callsByDay} /> : null}
      <Card>
        <CardHeader className="flex flex-row items-center justify-between gap-2">
          <CardTitle>{t("health.title")}</CardTitle>
          {h ? <Badge tone={h.status === "UP" ? "success" : h.status === "WARNING" ? "warning" : "danger"}>{t(`health.status.${h.status}`)}</Badge> : null}
        </CardHeader>
        <CardContent>
          {h ? (
            <dl className="grid gap-x-6 gap-y-2 text-sm sm:grid-cols-2 lg:grid-cols-3">
              {([
                ["database", t("health.latency", { ms: h.databaseLatencyMs })],
                ["schema", `V${h.schemaVersion}`],
                ["uptime", uptime(h.uptime)],
                ["memory", `${h.heapUsedMb} / ${h.heapMaxMb} MB · ${h.processors} CPU`],
                ["events", t("health.eventsValue", { pending: h.pendingEvents, stuck: h.failedEvents })],
                ["automation", t("health.automationValue", { queue: h.automationQueue, failed: h.automationFailed24h })],
                ["sessions", n(h.activeSessions)],
                ["locked", n(h.lockedLogins)],
                ["checked", formatDateTime(h.checkedAt, locale)],
              ] as const).map(([key, value]) => (
                <div key={key} className="flex justify-between gap-3 border-b py-1.5">
                  <dt className="text-muted-foreground">{t(`health.${key}`)}</dt>
                  <dd className="text-right tabular-nums">{value}</dd>
                </div>
              ))}
            </dl>
          ) : <Skeleton className="h-24" />}
        </CardContent>
      </Card>
    </div>
  );
}

/** Thirty daily counts as a compact bar strip; exact values are in each bar's tooltip and the table summary. */
function DailyBars({ title, data }: { title: string; data: PlatformOverview["callsByDay"] }) {
  const locale = useLocale();
  const max = Math.max(1, ...data.map((d) => d.count));
  const total = data.reduce((sum, d) => sum + d.count, 0);
  return (
    <Card>
      <CardHeader className="flex flex-row items-baseline justify-between gap-2">
        <CardTitle>{title}</CardTitle>
        <span className="text-sm tabular-nums text-muted-foreground">{formatNumber(total, locale)}</span>
      </CardHeader>
      <CardContent>
        <div className="flex h-24 items-end gap-[2px]" role="img" aria-label={`${title}: ${formatNumber(total, locale)}`}>
          {data.map((d) => (
            <div key={d.day} className="flex-1 rounded-t-[2px] bg-primary/80 hover:bg-primary"
              style={{ height: `${Math.max(2, (d.count / max) * 100)}%` }}
              title={`${formatDate(d.day, locale)}: ${formatNumber(d.count, locale)}`} />
          ))}
        </div>
        <div className="mt-1 flex justify-between text-xs text-muted-foreground">
          <span>{formatDate(data[0]?.day, locale)}</span><span>{formatDate(data[data.length - 1]?.day, locale)}</span>
        </div>
      </CardContent>
    </Card>
  );
}

// ---------------------------------------------------------------------------- workspaces

function Pager({ page, total, size, onPage }: { page: number; total: number; size: number; onPage: (p: number) => void }) {
  if (total <= size) return null;
  return (
    <div className="mt-3 flex items-center justify-end gap-2 text-sm">
      <Button variant="outline" size="sm" disabled={page === 0} onClick={() => onPage(page - 1)}>‹</Button>
      <span>{page + 1} / {Math.ceil(total / size)}</span>
      <Button variant="outline" size="sm" disabled={(page + 1) * size >= total} onClick={() => onPage(page + 1)}>›</Button>
    </div>
  );
}

function Workspaces() {
  const t = useTranslations("admin");
  const locale = useLocale();
  const [q, setQ] = useState("");
  const [filter, setFilter] = useState<"" | "true" | "false">("");
  const [page, setPage] = useState(0);
  const [open, setOpen] = useState<string | null>(null);
  const params = new URLSearchParams({ page: String(page), size: "25" });
  if (q) params.set("q", q);
  if (filter) params.set("suspended", filter);
  const list = useQuery({ queryKey: ["platform", "workspaces", q, filter, page], queryFn: () => platform<PlatformWorkspacePage>(`/workspaces?${params}`) });

  return (
    <Card>
      <CardContent className="space-y-3">
        <div className="flex flex-wrap gap-2">
          <Input className="max-w-xs" type="search" placeholder={t("searchWorkspaces")} aria-label={t("searchWorkspaces")}
            value={q} onChange={(e) => { setQ(e.target.value); setPage(0); }} />
          <Select className="w-44" aria-label={t("status")} value={filter} onChange={(e) => { setFilter(e.target.value as typeof filter); setPage(0); }}>
            <option value="">{t("allWorkspaces")}</option>
            <option value="false">{t("active")}</option>
            <option value="true">{t("suspended")}</option>
          </Select>
        </div>
        <div className="overflow-x-auto">
          <table className="w-full text-sm">
            <thead className="text-left text-xs text-muted-foreground">
              <tr>
                <th className="py-2 pr-3 font-medium">{t("workspace")}</th>
                <th className="py-2 pr-3 font-medium">{t("owner")}</th>
                <th className="py-2 pr-3 text-right font-medium">{t("members")}</th>
                <th className="py-2 pr-3 text-right font-medium">{t("leads")}</th>
                <th className="py-2 pr-3 text-right font-medium">{t("calls30")}</th>
                <th className="py-2 pr-3 font-medium">{t("lastCall")}</th>
                <th className="py-2 font-medium">{t("status")}</th>
              </tr>
            </thead>
            <tbody className="divide-y">
              {list.data?.items.map((w) => (
                <tr key={w.id}>
                  <td className="py-2 pr-3">
                    <button type="button" className="text-left font-medium text-primary hover:underline" onClick={() => setOpen(w.id)}>{w.name}</button>
                    <p className="text-xs text-muted-foreground">{formatDate(w.createdAt, locale)}</p>
                  </td>
                  <td className="py-2 pr-3">{w.ownerEmail ?? "—"}</td>
                  <td className="py-2 pr-3 text-right tabular-nums">{w.members}</td>
                  <td className="py-2 pr-3 text-right tabular-nums">{formatNumber(w.leads, locale)}</td>
                  <td className="py-2 pr-3 text-right tabular-nums">{formatNumber(w.calls30d, locale)}</td>
                  <td className="py-2 pr-3">{w.lastCallAt ? formatDate(w.lastCallAt, locale) : "—"}</td>
                  <td className="py-2">
                    {w.suspendedAt ? <Badge tone="danger" title={w.suspendedReason ?? undefined}>{t("suspended")}</Badge> : <Badge tone="success">{t("active")}</Badge>}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        <Pager page={page} total={list.data?.total ?? 0} size={25} onPage={setPage} />
      </CardContent>
      {open ? <WorkspaceDialog id={open} onClose={() => setOpen(null)} /> : null}
    </Card>
  );
}

function WorkspaceDialog({ id, onClose }: { id: string; onClose: () => void }) {
  const t = useTranslations("admin");
  const tRole = useTranslations("roles");
  const queryClient = useQueryClient();
  const [reason, setReason] = useState("");
  const details = useQuery({ queryKey: ["platform", "workspace", id], queryFn: () => platform<PlatformWorkspaceDetails>(`/workspaces/${id}`) });
  const refresh = () => queryClient.invalidateQueries({ queryKey: ["platform"] });
  const suspend = useMutation({
    mutationFn: () => platform(`/workspaces/${id}/suspend`, { method: "POST", body: { reason } }),
    onSuccess: () => { setReason(""); void refresh(); toast.success(t("suspendedToast")); }, onError,
  });
  const reactivate = useMutation({
    mutationFn: () => platform(`/workspaces/${id}/reactivate`, { method: "POST" }),
    onSuccess: () => { void refresh(); toast.success(t("reactivatedToast")); }, onError,
  });
  const override = useMutation({
    mutationFn: (v: { key: FeatureKey; enabled: boolean | null }) =>
      platform(`/workspaces/${id}/features/${v.key}`, { method: "PUT", body: { enabled: v.enabled } }),
    onSuccess: () => void refresh(), onError,
  });
  const d = details.data;

  return (
    <Dialog open onOpenChange={(o) => !o && onClose()}>
      <DialogContent title={d?.workspace.name ?? "…"} description={t("viewAudited")} className="max-w-2xl">
        {!d ? <Skeleton className="h-40" /> : (
          <div className="space-y-5 text-sm">
            <div className="grid grid-cols-3 gap-2 text-center">
              <StatCard label={t("automationRules")} value={d.automationRules} />
              <StatCard label={t("proposals")} value={d.proposals} />
              <StatCard label={t("openTickets")} value={d.openTickets} />
            </div>
            <section className="space-y-2">
              <h3 className="font-medium">{t("members")}</h3>
              <ul className="divide-y rounded-md border">
                {d.members.map((m) => (
                  <li key={m.userId} className="flex justify-between gap-2 px-3 py-1.5">
                    <span>{m.fullName} <span className="text-muted-foreground">{m.email}</span></span>
                    <span className="text-muted-foreground">{tRole(m.role)}</span>
                  </li>
                ))}
              </ul>
            </section>
            <section className="space-y-2">
              <h3 className="font-medium">{t("tabs.features")}</h3>
              <ul className="divide-y rounded-md border">
                {FEATURE_KEYS.map((key) => {
                  const own = d.overrides[key];
                  return (
                    <li key={key} className="flex items-center justify-between gap-2 px-3 py-1.5">
                      <span>{t(`features.${key}`)} <span className="text-xs text-muted-foreground">({d.features[key] ? t("on") : t("off")})</span></span>
                      <Select className="w-44" aria-label={t(`features.${key}`)} value={own === undefined ? "default" : String(own)}
                        onChange={(e) => override.mutate({ key, enabled: e.target.value === "default" ? null : e.target.value === "true" })}>
                        <option value="default">{t("useDefault")}</option>
                        <option value="true">{t("on")}</option>
                        <option value="false">{t("off")}</option>
                      </Select>
                    </li>
                  );
                })}
              </ul>
            </section>
            <section className="space-y-2">
              {d.workspace.suspendedAt ? (
                <div className="flex flex-wrap items-center justify-between gap-2 rounded-md border border-danger/40 bg-danger/5 p-3">
                  <span>{t("suspendedBecause", { reason: d.workspace.suspendedReason ?? "" })}</span>
                  <Button onClick={() => reactivate.mutate()} disabled={reactivate.isPending}>{t("reactivate")}</Button>
                </div>
              ) : (
                <form className="space-y-2" onSubmit={(e) => { e.preventDefault(); suspend.mutate(); }}>
                  <Field label={t("suspendReason")} htmlFor="suspend-reason" hint={t("suspendHint")}>
                    <Input id="suspend-reason" required maxLength={500} value={reason} onChange={(e) => setReason(e.target.value)} />
                  </Field>
                  <Button type="submit" variant="danger" disabled={suspend.isPending || !reason.trim()}>{t("suspend")}</Button>
                </form>
              )}
            </section>
          </div>
        )}
      </DialogContent>
    </Dialog>
  );
}

// ---------------------------------------------------------------------------- users

function Users() {
  const t = useTranslations("admin");
  const locale = useLocale();
  const queryClient = useQueryClient();
  const [q, setQ] = useState("");
  const [page, setPage] = useState(0);
  const [disabling, setDisabling] = useState<{ id: string; email: string } | null>(null);
  const [reason, setReason] = useState("");
  const params = new URLSearchParams({ page: String(page), size: "25" });
  if (q) params.set("q", q);
  const list = useQuery({ queryKey: ["platform", "users", q, page], queryFn: () => platform<PlatformUserPage>(`/users?${params}`) });
  const refresh = () => queryClient.invalidateQueries({ queryKey: ["platform"] });
  const disable = useMutation({
    mutationFn: () => platform(`/users/${disabling?.id}/disable`, { method: "POST", body: { reason } }),
    onSuccess: () => { setDisabling(null); setReason(""); void refresh(); toast.success(t("disabledToast")); }, onError,
  });
  const enable = useMutation({
    mutationFn: (id: string) => platform(`/users/${id}/enable`, { method: "POST" }),
    onSuccess: () => { void refresh(); toast.success(t("enabledToast")); }, onError,
  });

  return (
    <Card>
      <CardContent className="space-y-3">
        <Input className="max-w-xs" type="search" placeholder={t("searchUsers")} aria-label={t("searchUsers")}
          value={q} onChange={(e) => { setQ(e.target.value); setPage(0); }} />
        <div className="overflow-x-auto">
          <table className="w-full text-sm">
            <thead className="text-left text-xs text-muted-foreground">
              <tr>
                <th className="py-2 pr-3 font-medium">{t("user")}</th>
                <th className="py-2 pr-3 font-medium">{t("registered")}</th>
                <th className="py-2 pr-3 font-medium">{t("lastLogin")}</th>
                <th className="py-2 pr-3 text-right font-medium">{t("workspacesCount")}</th>
                <th className="py-2 pr-3 font-medium">2FA</th>
                <th className="py-2 font-medium">{t("status")}</th>
              </tr>
            </thead>
            <tbody className="divide-y">
              {list.data?.items.map((u) => (
                <tr key={u.id}>
                  <td className="py-2 pr-3">
                    <p className="font-medium">{u.fullName} {u.operator ? <Badge tone="primary">{t("operator")}</Badge> : null}</p>
                    <p className="text-xs text-muted-foreground">{u.email}</p>
                  </td>
                  <td className="py-2 pr-3">{formatDate(u.createdAt, locale)}</td>
                  <td className="py-2 pr-3">{u.lastLoginAt ? formatDateTime(u.lastLoginAt, locale) : "—"}</td>
                  <td className="py-2 pr-3 text-right tabular-nums">{u.workspaces}</td>
                  <td className="py-2 pr-3">{u.twoFactor ? t("on") : t("off")}</td>
                  <td className="py-2">
                    {u.disabledAt ? (
                      <span className="flex items-center gap-2">
                        <Badge tone="danger" title={u.disabledReason ?? undefined}>{t("disabled")}</Badge>
                        <Button variant="ghost" size="sm" onClick={() => enable.mutate(u.id)}>{t("enable")}</Button>
                      </span>
                    ) : u.operator ? <Badge tone="success">{t("active")}</Badge> : (
                      <Button variant="ghost" size="sm" aria-label={`${t("disable")}: ${u.email}`}
                        onClick={() => setDisabling({ id: u.id, email: u.email })}>{t("disable")}</Button>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        <Pager page={page} total={list.data?.total ?? 0} size={25} onPage={setPage} />
      </CardContent>
      {disabling ? (
        <Dialog open onOpenChange={(o) => !o && setDisabling(null)}>
          <DialogContent title={t("disableTitle")} description={t("disableHint", { email: disabling.email })}>
            <form className="space-y-3" onSubmit={(e) => { e.preventDefault(); disable.mutate(); }}>
              <Field label={t("reason")} htmlFor="disable-reason">
                <Input id="disable-reason" required maxLength={500} value={reason} onChange={(e) => setReason(e.target.value)} />
              </Field>
              <div className="flex justify-end">
                <Button type="submit" variant="danger" disabled={disable.isPending || !reason.trim()}>{t("disable")}</Button>
              </div>
            </form>
          </DialogContent>
        </Dialog>
      ) : null}
    </Card>
  );
}

// ---------------------------------------------------------------------------- feature flags

function Features() {
  const t = useTranslations("admin");
  const locale = useLocale();
  const queryClient = useQueryClient();
  const flags = useQuery({ queryKey: ["platform", "features"], queryFn: () => platform<FeatureFlag[]>("/features") });
  const set = useMutation({
    mutationFn: (f: FeatureFlag) => platform(`/features/${f.key}`, { method: "PUT", body: { enabled: !f.enabled } }),
    onSuccess: () => { void queryClient.invalidateQueries({ queryKey: ["platform"] }); void queryClient.invalidateQueries({ queryKey: ["features"] }); },
    onError,
  });
  return (
    <Card>
      <CardHeader><CardTitle>{t("featuresTitle")}</CardTitle></CardHeader>
      <CardContent className="space-y-2">
        <p className="text-sm text-muted-foreground">{t("featuresHint")}</p>
        <ul className="divide-y rounded-md border">
          {flags.data?.map((f) => (
            <li key={f.key} className="flex items-center justify-between gap-3 px-3 py-2 text-sm">
              <div>
                <p className="font-medium">{t(`features.${f.key}`)}</p>
                {f.updatedAt ? <p className="text-xs text-muted-foreground">{formatDateTime(f.updatedAt, locale)}</p> : null}
              </div>
              <label className="flex items-center gap-2">
                <input type="checkbox" className="size-4 accent-primary" checked={f.enabled} onChange={() => set.mutate(f)}
                  aria-label={t(`features.${f.key}`)} />
                {f.enabled ? t("on") : t("off")}
              </label>
            </li>
          ))}
        </ul>
      </CardContent>
    </Card>
  );
}

// ---------------------------------------------------------------------------- tickets

function Tickets() {
  const t = useTranslations("admin");
  const ts = useTranslations("support");
  const locale = useLocale();
  const [status, setStatus] = useState<TicketStatus | "">("OPEN");
  const [category, setCategory] = useState<TicketCategory | "">("");
  const [page, setPage] = useState(0);
  const [open, setOpen] = useState<SupportTicket | null>(null);
  const params = new URLSearchParams({ page: String(page), size: "25" });
  if (status) params.set("status", status);
  if (category) params.set("category", category);
  const list = useQuery({ queryKey: ["platform", "tickets", status, category, page], queryFn: () => platform<SupportTicketPage>(`/tickets?${params}`) });

  return (
    <Card>
      <CardContent className="space-y-3">
        <div className="flex flex-wrap gap-2">
          <Select className="w-44" aria-label={t("status")} value={status} onChange={(e) => { setStatus(e.target.value as TicketStatus | ""); setPage(0); }}>
            <option value="">{t("allStatuses")}</option>
            {TICKET_STATUSES.map((s) => <option key={s} value={s}>{ts(`statuses.${s}`)}</option>)}
          </Select>
          <Select className="w-44" aria-label={ts("category")} value={category} onChange={(e) => { setCategory(e.target.value as TicketCategory | ""); setPage(0); }}>
            <option value="">{t("allCategories")}</option>
            {TICKET_CATEGORIES.map((c) => <option key={c} value={c}>{ts(`categories.${c}`)}</option>)}
          </Select>
        </div>
        {list.data?.total === 0 ? <p className="text-sm text-muted-foreground">{t("noTickets")}</p> : (
          <ul className="divide-y rounded-md border">
            {list.data?.items.map((ticket) => (
              <li key={ticket.id}>
                <button type="button" className="flex w-full items-start justify-between gap-3 px-3 py-2 text-left text-sm hover:bg-muted/50"
                  onClick={() => setOpen(ticket)}>
                  <span className="min-w-0">
                    <span className="block truncate font-medium">{ticket.subject}</span>
                    <span className="block text-xs text-muted-foreground">
                      {ticket.reporterEmail ?? "—"}{ticket.workspaceName ? ` · ${ticket.workspaceName}` : ""} · {formatDateTime(ticket.createdAt, locale)}
                    </span>
                  </span>
                  <span className="flex shrink-0 gap-1">
                    <Badge tone={ticket.category === "ABUSE" ? "danger" : ticket.category === "BUG" ? "warning" : "neutral"}>{ts(`categories.${ticket.category}`)}</Badge>
                    <Badge tone={ticket.status === "RESOLVED" ? "success" : ticket.status === "IN_PROGRESS" ? "primary" : "neutral"}>{ts(`statuses.${ticket.status}`)}</Badge>
                  </span>
                </button>
              </li>
            ))}
          </ul>
        )}
        <Pager page={page} total={list.data?.total ?? 0} size={25} onPage={setPage} />
      </CardContent>
      {open ? <TicketDialog ticket={open} onClose={() => setOpen(null)} /> : null}
    </Card>
  );
}

function TicketDialog({ ticket, onClose }: { ticket: SupportTicket; onClose: () => void }) {
  const t = useTranslations("admin");
  const ts = useTranslations("support");
  const tc = useTranslations("common");
  const queryClient = useQueryClient();
  const [status, setStatus] = useState<TicketStatus>(ticket.status);
  const [note, setNote] = useState(ticket.operatorNote ?? "");
  const save = useMutation({
    mutationFn: () => platform(`/tickets/${ticket.id}`, { method: "PUT", body: { status, operatorNote: note || null } }),
    onSuccess: () => { void queryClient.invalidateQueries({ queryKey: ["platform"] }); toast.success(tc("saved")); onClose(); },
    onError,
  });
  return (
    <Dialog open onOpenChange={(o) => !o && onClose()}>
      <DialogContent title={ticket.subject} description={`${ts(`categories.${ticket.category}`)} · ${ticket.reporterEmail ?? "—"}`}>
        <form className="space-y-3" onSubmit={(e) => { e.preventDefault(); save.mutate(); }}>
          <p className="whitespace-pre-wrap rounded-md bg-muted/50 p-3 text-sm">{ticket.body}</p>
          {ticket.pageUrl ? <p className="text-xs text-muted-foreground">{t("page")}: {ticket.pageUrl}</p> : null}
          <Field label={t("status")} htmlFor="ticket-status">
            <Select id="ticket-status" value={status} onChange={(e) => setStatus(e.target.value as TicketStatus)}>
              {TICKET_STATUSES.map((s) => <option key={s} value={s}>{ts(`statuses.${s}`)}</option>)}
            </Select>
          </Field>
          <Field label={t("replyToUser")} htmlFor="ticket-note" hint={t("replyHint")}>
            <Textarea id="ticket-note" rows={3} maxLength={5000} value={note} onChange={(e) => setNote(e.target.value)} />
          </Field>
          <div className="flex justify-end"><Button type="submit" disabled={save.isPending}>{tc("save")}</Button></div>
        </form>
      </DialogContent>
    </Dialog>
  );
}

// ---------------------------------------------------------------------------- operator log

function OperatorLog() {
  const t = useTranslations("admin");
  const locale = useLocale();
  const [page, setPage] = useState(0);
  const log = useQuery({ queryKey: ["platform", "log", page], queryFn: () => platform<PlatformOperatorLog>(`/operator-log?page=${page}&size=50`) });
  return (
    <Card>
      <CardContent className="space-y-3">
        <p className="text-sm text-muted-foreground">{t("logHint")}</p>
        <ul className="divide-y rounded-md border text-sm">
          {log.data?.items.map((a) => (
            <li key={a.id} className="grid gap-1 px-3 py-2 sm:grid-cols-[10rem_1fr_auto]">
              <span className="text-muted-foreground">{formatDateTime(a.createdAt, locale)}</span>
              <span>
                <span className="font-medium">{t.has(`actions.${a.action.replace(".", "_")}`) ? t(`actions.${a.action.replace(".", "_")}`) : a.action}</span>
                {a.workspaceName ? <span className="text-muted-foreground"> · {a.workspaceName}</span> : null}
                {a.detail && a.detail !== "{}" ? <span className="block break-all text-xs text-muted-foreground">{a.detail}</span> : null}
              </span>
              <span className="text-muted-foreground">{a.operatorEmail}</span>
            </li>
          ))}
        </ul>
        <Pager page={page} total={log.data?.total ?? 0} size={50} onPage={setPage} />
      </CardContent>
    </Card>
  );
}
