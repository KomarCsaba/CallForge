"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Globe, RefreshCw } from "lucide-react";
import { useLocale, useTranslations } from "next-intl";
import { toast } from "sonner";
import { api } from "@/api/client";
import type { DiscoverySegment, LeadDetails, WebsiteAnalysis, WebsiteCheck } from "@/api/types";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { formatDateTime } from "@/lib/utils";
import { useWorkspaceStore } from "@/stores/workspace";

export const SEGMENT_TONE: Record<DiscoverySegment, "neutral" | "primary" | "success" | "warning" | "danger"> = {
  NONE: "danger", UNCHECKED: "neutral", PENDING: "primary", UNREACHABLE: "danger", OUTDATED: "warning", OK: "success",
};

export function SegmentBadge({ segment, score }: { segment: DiscoverySegment; score?: number | null }) {
  const t = useTranslations("discovery.segments");
  return (
    <Badge tone={SEGMENT_TONE[segment]} data-testid="segment">
      {t(segment)}{score != null && (segment === "OK" || segment === "OUTDATED") ? ` · ${score}` : ""}
    </Badge>
  );
}

/** The issues found on a website, most severe first. */
export function WebsiteIssues({ check }: { check: WebsiteCheck }) {
  const t = useTranslations("discovery.issues");
  const analysis = check.result as WebsiteAnalysis | undefined;
  if (!analysis) return null;
  const order = { HIGH: 0, MEDIUM: 1, LOW: 2 };
  const issues = [...analysis.issues].sort((a, b) => order[a.severity] - order[b.severity]);
  if (!issues.length) return <p className="text-sm text-success">{t("none")}</p>;
  return (
    <ul className="space-y-1 text-sm">
      {issues.map((i) => (
        <li key={i.code} className="flex items-center gap-2">
          <span className={i.severity === "HIGH" ? "size-2 rounded-full bg-danger" : i.severity === "MEDIUM" ? "size-2 rounded-full bg-warning" : "size-2 rounded-full bg-muted-foreground"} aria-hidden />
          {t.has(i.code) ? t(i.code) : i.code}
        </li>
      ))}
    </ul>
  );
}

/** Website analysis of a lead's company site, shown on the lead page. */
export function LeadWebsiteCard({ lead, readOnly }: { lead: LeadDetails; readOnly: boolean }) {
  const t = useTranslations("discovery");
  const locale = useLocale();
  const ws = useWorkspaceStore((s) => s.workspaceId);
  const queryClient = useQueryClient();
  const check = useQuery({
    queryKey: ["lead-website", ws, lead.id],
    queryFn: async () => (await api<WebsiteCheck | undefined>(`/leads/${lead.id}/website-check`)) ?? null,
    enabled: !!ws && !!lead.company.website,
    refetchInterval: (q) => (q.state.data && q.state.data.status !== "DONE" ? 3000 : false),
  });
  const run = useMutation({
    mutationFn: () => api<WebsiteCheck | undefined>(`/leads/${lead.id}/website-check`, { method: "POST" }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ["lead-website"] }),
    onError: (e) => toast.error((e as Error).message),
  });
  if (!lead.company.website) return null;
  const c = check.data;
  const analysis = c?.result as WebsiteAnalysis | undefined;
  return (
    <Card data-testid="website-card">
      <CardHeader>
        <CardTitle className="flex items-center gap-2"><Globe className="size-4" /> {t("websiteCheck")}</CardTitle>
        {!readOnly ? (
          <Button size="sm" variant="outline" onClick={() => run.mutate()} disabled={run.isPending || c?.status === "PENDING" || c?.status === "RUNNING"}>
            <RefreshCw /> {c ? t("recheck") : t("check")}
          </Button>
        ) : null}
      </CardHeader>
      <CardContent className="space-y-2">
        {!c ? <p className="text-sm text-muted-foreground">{t("notChecked")}</p> : (
          <>
            <div className="flex flex-wrap items-center gap-2 text-sm">
              <SegmentBadge segment={c.segment} score={c.score} />
              {c.checkedAt ? <span className="text-xs text-muted-foreground">{formatDateTime(c.checkedAt, locale)}</span> : null}
              {analysis?.responseMs != null ? <span className="text-xs text-muted-foreground">{t("responseTime", { ms: analysis.responseMs })}</span> : null}
            </div>
            {analysis?.title ? <p className="truncate text-sm font-medium">{analysis.title}</p> : null}
            <WebsiteIssues check={c} />
          </>
        )}
      </CardContent>
    </Card>
  );
}
