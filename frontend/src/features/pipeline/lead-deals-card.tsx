"use client";

import { useQuery } from "@tanstack/react-query";
import { Plus } from "lucide-react";
import { useLocale, useTranslations } from "next-intl";
import { useState } from "react";
import { api } from "@/api/client";
import type { DealView } from "@/api/types";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { usePipelines } from "@/features/shared/hooks";
import { formatMoney } from "@/lib/utils";
import { useWorkspaceStore } from "@/stores/workspace";
import { DealDialog } from "./deal-dialog";

export function LeadDealsCard({ leadId, leadName, readOnly }: { leadId: string; leadName: string; readOnly: boolean }) {
  const t = useTranslations("pipeline");
  const locale = useLocale();
  const ws = useWorkspaceStore((s) => s.workspaceId);
  const { data: pipelines = [] } = usePipelines();
  const [editing, setEditing] = useState<DealView | null>(null);
  const [creating, setCreating] = useState(false);
  const deals = useQuery({
    queryKey: ["deals", ws, "lead", leadId],
    queryFn: () => api<DealView[]>(`/leads/${leadId}/deals`),
    enabled: !!ws,
  });
  const pipelineOf = (d?: DealView) => pipelines.find((p) => p.id === d?.pipelineId) ?? pipelines.find((p) => p.isDefault);
  const stageName = (d: DealView) => pipelineOf(d)?.stages.find((s) => s.id === d.stageId)?.name;

  return (
    <Card>
      <CardHeader>
        <CardTitle>{t("deals")}</CardTitle>
        {!readOnly ? (
          <Button size="sm" variant="outline" onClick={() => setCreating(true)}><Plus /> {t("newDeal")}</Button>
        ) : null}
      </CardHeader>
      <CardContent className="space-y-2">
        {deals.data?.length === 0 ? <p className="text-sm text-muted-foreground">{t("noDeals")}</p> : null}
        {deals.data?.map((d) => (
          <button key={d.id} type="button" onClick={() => setEditing(d)}
                  className="flex w-full items-center justify-between gap-2 rounded-md border px-3 py-2 text-left text-sm hover:bg-muted">
            <span className="min-w-0">
              <span className="block truncate font-medium">{d.title}</span>
              <span className="text-xs text-muted-foreground">{stageName(d)}</span>
            </span>
            <span className="flex shrink-0 flex-col items-end gap-0.5">
              <span className="tabular-nums">{formatMoney(d.value, d.currency, locale)}</span>
              {d.status !== "OPEN" ? <Badge tone={d.status === "WON" ? "success" : "danger"}>{t(`status.${d.status}`)}</Badge> : null}
            </span>
          </button>
        ))}
      </CardContent>
      <DealDialog open={creating} onOpenChange={setCreating} pipeline={pipelineOf()} leadId={leadId} leadName={leadName} />
      <DealDialog open={!!editing} onOpenChange={(o) => !o && setEditing(null)} pipeline={pipelineOf(editing ?? undefined)}
                  deal={editing ?? undefined} />
    </Card>
  );
}
