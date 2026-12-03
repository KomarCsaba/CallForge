"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Download, Globe, History, Search, Telescope } from "lucide-react";
import { useLocale, useTranslations } from "next-intl";
import { useMemo, useState } from "react";
import { toast } from "sonner";
import { api } from "@/api/client";
import type {
  DiscoveryImportResult, DiscoveryResult, DiscoverySearch, DiscoverySearchRequest, DiscoverySearchSummary, DiscoverySegment,
  DiscoveryStatus,
} from "@/api/types";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Field, Input, Select } from "@/components/ui/input";
import { EmptyState, PageHeader, Skeleton } from "@/components/ui/misc";
import { Link } from "@/i18n/navigation";
import { useCampaigns, useCan } from "@/features/shared/hooks";
import { formatDateTime } from "@/lib/utils";
import { useWorkspaceStore } from "@/stores/workspace";
import { SegmentBadge, WebsiteIssues } from "./website-check";

type Filter = "ALL" | "NEW" | "EXISTING" | DiscoverySegment;
const FILTERS: Filter[] = ["ALL", "NEW", "NONE", "OUTDATED", "UNREACHABLE", "OK", "UNCHECKED", "EXISTING"];
const COUNTRIES = ["HU", "AT", "DE", "SK", "RO", "CZ", "PL", "GB", "US"];

function matches(r: DiscoveryResult, f: Filter) {
  const known = !!(r.existingLeadId ?? r.importedLeadId);
  if (f === "ALL") return true;
  if (f === "EXISTING") return known;
  if (f === "NEW") return !known;
  return r.segment === f;
}

/** Find companies in business directories, segment them by their website and import them as leads. */
export function DiscoveryPage() {
  const t = useTranslations("discovery");
  const locale = useLocale();
  const ws = useWorkspaceStore((s) => s.workspaceId);
  const can = useCan();
  const queryClient = useQueryClient();
  const campaigns = useCampaigns();
  const [form, setForm] = useState<DiscoverySearchRequest>({ keywords: "", industry: "", city: "", country: "HU", limit: 20 });
  const [searchId, setSearchId] = useState<string | null>(null);
  const [filter, setFilter] = useState<Filter>("ALL");
  const [selected, setSelected] = useState<Set<string>>(new Set());
  const [campaignId, setCampaignId] = useState("");

  const status = useQuery({ queryKey: ["discovery-status", ws], queryFn: () => api<DiscoveryStatus>("/discovery/status"), enabled: !!ws });
  const history = useQuery({ queryKey: ["discovery-history", ws], queryFn: () => api<DiscoverySearchSummary[]>("/discovery/searches"), enabled: !!ws });
  const search = useQuery({
    queryKey: ["discovery-search", ws, searchId],
    queryFn: () => api<DiscoverySearch>(`/discovery/searches/${searchId}`),
    enabled: !!ws && !!searchId,
    refetchInterval: (q) => (q.state.data?.results.some((r) => r.segment === "PENDING") ? 3000 : false),
  });

  const refresh = () => {
    void queryClient.invalidateQueries({ queryKey: ["discovery-search"] });
    void queryClient.invalidateQueries({ queryKey: ["discovery-history"] });
    void queryClient.invalidateQueries({ queryKey: ["discovery-status"] });
  };

  const run = useMutation({
    mutationFn: () => api<DiscoverySearch>("/discovery/searches", { method: "POST", body: form }),
    onSuccess: (data) => {
      queryClient.setQueryData(["discovery-search", ws, data.search.id], data);
      setSearchId(data.search.id);
      setSelected(new Set());
      setFilter("ALL");
      refresh();
    },
    onError: (e) => toast.error((e as Error).message),
  });
  const check = useMutation({
    mutationFn: (ids: string[]) => api<{ queued: number }>(`/discovery/searches/${searchId}/website-checks`, { method: "POST", body: { resultIds: ids } }),
    onSuccess: (r) => { toast.success(t("checksQueued", { count: r.queued })); refresh(); },
    onError: (e) => toast.error((e as Error).message),
  });
  const importMut = useMutation({
    mutationFn: (ids: string[]) => api<DiscoveryImportResult>(`/discovery/searches/${searchId}/import`, {
      method: "POST", body: { resultIds: ids, campaignId: campaignId || undefined },
    }),
    onSuccess: (r) => { toast.success(t("imported", { imported: r.imported, skipped: r.skipped })); setSelected(new Set()); refresh(); },
    onError: (e) => toast.error((e as Error).message),
  });

  const results = useMemo(() => search.data?.results ?? [], [search.data]);
  const visible = results.filter((r) => matches(r, filter));
  const counts = useMemo(() => Object.fromEntries(FILTERS.map((f) => [f, results.filter((r) => matches(r, f)).length])), [results]);
  const selectable = visible.filter((r) => !r.existingLeadId && !r.importedLeadId);
  const selectedIds = [...selected].filter((id) => results.some((r) => r.id === id));
  const allSelected = selectable.length > 0 && selectable.every((r) => selected.has(r.id));
  const toggle = (id: string) => setSelected((s) => { const n = new Set(s); if (n.has(id)) n.delete(id); else n.add(id); return n; });

  if (status.isPending) return <><PageHeader title={t("title")} /><Skeleton className="h-40" /></>;
  const s = status.data;
  const available = !!s?.enabled && (s?.sources.length ?? 0) > 0;
  const quotaLeft = s ? Math.max(s.dailyQuota - s.usedToday, 0) : 0;

  return (
    <>
      <PageHeader title={t("title")}>
        {s ? <Badge tone={quotaLeft > 0 ? "neutral" : "danger"} data-testid="quota">{t("quota", { used: s.usedToday, total: s.dailyQuota })}</Badge> : null}
      </PageHeader>
      {!available ? (
        <EmptyState icon={<Telescope />} title={s?.enabled ? t("notConfigured") : t("disabled")}>
          {s?.enabled ? t("notConfiguredHint") : null}
        </EmptyState>
      ) : (
        <div className="grid gap-4 lg:grid-cols-[1fr_18rem]">
          <div className="min-w-0 space-y-4">
            <Card>
              <CardContent className="pt-4">
                <form
                  className="grid gap-3 sm:grid-cols-2 lg:grid-cols-[1fr_1fr_1fr_6rem_6rem_auto] lg:items-end"
                  onSubmit={(e) => { e.preventDefault(); run.mutate(); }}
                >
                  <Field label={t("keywords")} htmlFor="d-keywords">
                    <Input id="d-keywords" value={form.keywords ?? ""} placeholder={t("keywordsHint")} onChange={(e) => setForm({ ...form, keywords: e.target.value })} />
                  </Field>
                  <Field label={t("industry")} htmlFor="d-industry">
                    <Input id="d-industry" value={form.industry ?? ""} placeholder={t("industryHint")} onChange={(e) => setForm({ ...form, industry: e.target.value })} />
                  </Field>
                  <Field label={t("city")} htmlFor="d-city">
                    <Input id="d-city" value={form.city ?? ""} onChange={(e) => setForm({ ...form, city: e.target.value })} />
                  </Field>
                  <Field label={t("country")} htmlFor="d-country">
                    <Select id="d-country" value={form.country ?? "HU"} onChange={(e) => setForm({ ...form, country: e.target.value })}>
                      {COUNTRIES.map((c) => <option key={c} value={c}>{c}</option>)}
                    </Select>
                  </Field>
                  <Field label={t("limit")} htmlFor="d-limit">
                    <Select id="d-limit" value={form.limit ?? 20} onChange={(e) => setForm({ ...form, limit: Number(e.target.value) })}>
                      {[10, 20, 40, 60].map((n) => <option key={n} value={n}>{n}</option>)}
                    </Select>
                  </Field>
                  <Button type="submit" disabled={run.isPending || quotaLeft === 0 || !can.editLeads || !(form.keywords?.trim() || form.industry?.trim())}>
                    <Search /> {t("search")}
                  </Button>
                </form>
                {s && s.sources.length ? (
                  <p className="mt-2 text-xs text-muted-foreground">
                    {t("sourceNote", { source: s.sources.map((x) => t.has(`sources.${x.id}`) ? t(`sources.${x.id}`) : x.id).join(", ") })}
                  </p>
                ) : null}
              </CardContent>
            </Card>

            {!searchId ? (
              <EmptyState icon={<Search />} title={t("startTitle")}>{t("startHint")}</EmptyState>
            ) : search.isPending ? <Skeleton className="h-64" /> : (
              <Card>
                <CardHeader className="flex-wrap gap-2">
                  <CardTitle>{t("results", { count: results.length })}</CardTitle>
                  <div className="flex flex-wrap items-center gap-2">
                    <Button size="sm" variant="outline" disabled={!selectedIds.length || check.isPending}
                      onClick={() => check.mutate(selectedIds)}>
                      <Globe /> {t("checkWebsites")}
                    </Button>
                    <Select aria-label={t("campaign")} className="h-8 w-44" value={campaignId} onChange={(e) => setCampaignId(e.target.value)}>
                      <option value="">{t("noCampaign")}</option>
                      {campaigns.data?.filter((c) => c.status !== "COMPLETED").map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
                    </Select>
                    <Button size="sm" disabled={!selectedIds.length || importMut.isPending} onClick={() => importMut.mutate(selectedIds)}>
                      <Download /> {t("import", { count: selectedIds.length })}
                    </Button>
                  </div>
                </CardHeader>
                <CardContent className="space-y-3">
                  <div className="flex flex-wrap gap-1.5" role="group" aria-label={t("filter")}>
                    {FILTERS.map((f) => (
                      <Button key={f} size="sm" variant={filter === f ? "default" : "outline"} aria-pressed={filter === f}
                        className="h-7 rounded-full px-3 text-xs" onClick={() => setFilter(f)}>
                        {t(`filters.${f}`)} <span className="text-muted-foreground">{counts[f]}</span>
                      </Button>
                    ))}
                  </div>
                  <div className="overflow-x-auto">
                    <table className="w-full text-sm">
                      <thead className="text-left text-xs text-muted-foreground">
                        <tr className="border-b">
                          <th className="w-8 py-2">
                            <input type="checkbox" aria-label={t("selectAll")} checked={allSelected} disabled={!selectable.length}
                              onChange={() => setSelected(allSelected ? new Set() : new Set(selectable.map((r) => r.id)))} />
                          </th>
                          <th className="py-2">{t("company")}</th>
                          <th className="py-2">{t("phone")}</th>
                          <th className="py-2">{t("website")}</th>
                          <th className="py-2">{t("leadColumn")}</th>
                        </tr>
                      </thead>
                      <tbody>
                        {visible.map((r) => {
                          const leadId = r.importedLeadId ?? r.existingLeadId;
                          return (
                            <tr key={r.id} className="border-b align-top last:border-0" data-testid="discovery-result">
                              <td className="py-2">
                                <input type="checkbox" aria-label={r.name} checked={selected.has(r.id)} disabled={!!leadId} onChange={() => toggle(r.id)} />
                              </td>
                              <td className="py-2">
                                <div className="font-medium">{r.name}</div>
                                <div className="text-xs text-muted-foreground">{[r.category, r.address].filter(Boolean).join(" · ")}</div>
                              </td>
                              <td className="whitespace-nowrap py-2">{r.phone ?? "—"}</td>
                              <td className="py-2">
                                <div className="flex flex-col gap-1">
                                  {r.website ? (
                                    <a href={r.website} target="_blank" rel="noopener noreferrer nofollow" className="max-w-56 truncate text-primary hover:underline">
                                      {r.website.replace(/^https?:\/\/(www\.)?/, "").replace(/\/$/, "")}
                                    </a>
                                  ) : null}
                                  <span><SegmentBadge segment={r.segment} score={r.websiteCheck?.score} /></span>
                                  {r.websiteCheck?.status === "DONE" ? (
                                    <details className="text-xs">
                                      <summary className="cursor-pointer text-muted-foreground">{t("details")}</summary>
                                      <div className="mt-1"><WebsiteIssues check={r.websiteCheck} /></div>
                                    </details>
                                  ) : null}
                                </div>
                              </td>
                              <td className="py-2">
                                {leadId ? (
                                  <Link href={`/leads/${leadId}`} className="text-primary hover:underline">
                                    {r.importedLeadId ? t("importedLead") : t("existingLead")}
                                  </Link>
                                ) : <span className="text-muted-foreground">{t("newCompany")}</span>}
                              </td>
                            </tr>
                          );
                        })}
                      </tbody>
                    </table>
                    {!visible.length ? <p className="py-6 text-center text-sm text-muted-foreground">{t("noResults")}</p> : null}
                  </div>
                </CardContent>
              </Card>
            )}
          </div>

          <Card className="h-fit">
            <CardHeader><CardTitle className="flex items-center gap-2"><History className="size-4" /> {t("history")}</CardTitle></CardHeader>
            <CardContent>
              {!history.data?.length ? <p className="text-sm text-muted-foreground">{t("noHistory")}</p> : (
                <ul className="space-y-1">
                  {history.data.map((h) => {
                    const c = h.criteria as Record<string, string | number | null>;
                    const label = [c.keywords, c.industry, c.city].filter(Boolean).join(" · ") || "—";
                    return (
                      <li key={h.id}>
                        <button type="button" onClick={() => { setSearchId(h.id); setSelected(new Set()); setFilter("ALL"); }}
                          className={`w-full rounded-md px-2 py-1.5 text-left text-sm hover:bg-muted ${h.id === searchId ? "bg-muted" : ""}`}>
                          <span className="block truncate font-medium">{label}</span>
                          <span className="block text-xs text-muted-foreground">
                            {formatDateTime(h.createdAt, locale)} · {t("resultCount", { count: h.resultCount })} · {t.has(`sources.${h.source}`) ? t(`sources.${h.source}`) : h.source}
                          </span>
                        </button>
                      </li>
                    );
                  })}
                </ul>
              )}
              <p className="mt-3 text-xs text-muted-foreground">{t("compliance")}</p>
            </CardContent>
          </Card>
        </div>
      )}
    </>
  );
}
