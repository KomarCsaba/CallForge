"use client";

import { useQuery } from "@tanstack/react-query";
import { Megaphone, Plus } from "lucide-react";
import { useLocale, useTranslations } from "next-intl";
import { useState } from "react";
import { api } from "@/api/client";
import type { CampaignStatus, CampaignView, QueueStats } from "@/api/types";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { EmptyState, PageHeader, Progress, Skeleton } from "@/components/ui/misc";
import { useCampaigns, useCan, useCurrentWorkspace } from "@/features/shared/hooks";
import { Link, useRouter } from "@/i18n/navigation";
import { formatMoney } from "@/lib/utils";
import { CampaignFormDialog } from "./campaign-form-dialog";

export const CAMPAIGN_TONE: Record<CampaignStatus, "neutral" | "success" | "warning" | "primary"> = {
  DRAFT: "neutral", ACTIVE: "success", PAUSED: "warning", COMPLETED: "primary",
};

export function CampaignList() {
  const t = useTranslations("campaigns");
  const { data: campaigns, isPending } = useCampaigns();
  const can = useCan();
  const router = useRouter();
  const [creating, setCreating] = useState(false);

  return (
    <div>
      <PageHeader title={t("title")}>
        {can.manageCampaigns ? <Button onClick={() => setCreating(true)}><Plus /> {t("new")}</Button> : null}
      </PageHeader>
      {isPending ? <Skeleton className="h-40" /> : !campaigns?.length ? (
        <Card><EmptyState icon={<Megaphone />} title={t("empty")} /></Card>
      ) : (
        <div className="grid gap-3 md:grid-cols-2 xl:grid-cols-3">
          {campaigns.map((c) => <CampaignCard key={c.id} campaign={c} />)}
        </div>
      )}
      <CampaignFormDialog open={creating} onOpenChange={setCreating} onSaved={(c) => router.push(`/campaigns/${c.id}`)} />
    </div>
  );
}

function CampaignCard({ campaign }: { campaign: CampaignView }) {
  const t = useTranslations("campaigns");
  const ts = useTranslations("campaignStatus");
  const locale = useLocale();
  const workspace = useCurrentWorkspace();
  const { data: stats } = useQuery({
    queryKey: ["queue-stats", campaign.id],
    queryFn: () => api<QueueStats>(`/campaigns/${campaign.id}/queue/stats`),
  });
  const total = stats ? stats.pending + stats.inProgress + stats.done + stats.exhausted : 0;
  const finished = stats ? stats.done + stats.exhausted : 0;
  return (
    <Link href={`/campaigns/${campaign.id}`} className="block">
      <Card className="h-full transition-colors hover:bg-muted/30">
        <CardContent className="space-y-3">
          <div className="flex items-start justify-between gap-2">
            <div className="min-w-0">
              <p className="truncate font-medium">{campaign.name}</p>
              <p className="truncate text-sm text-muted-foreground">
                {[campaign.offerName, workspace && campaign.offerValue != null
                  ? formatMoney(campaign.offerValue, workspace.currency, locale) : null].filter(Boolean).join(" · ") || " "}
              </p>
            </div>
            <Badge tone={CAMPAIGN_TONE[campaign.status]}>{ts(campaign.status)}</Badge>
          </div>
          <Progress value={total ? finished / total : 0} />
          <div className="grid grid-cols-3 text-xs">
            <div><p className="text-muted-foreground">{t("dueNow")}</p><p className="font-semibold tabular-nums">{stats?.dueNow ?? "–"}</p></div>
            <div><p className="text-muted-foreground">{t("pending")}</p><p className="font-semibold tabular-nums">{stats?.pending ?? "–"}</p></div>
            <div><p className="text-muted-foreground">{t("done")}</p><p className="font-semibold tabular-nums">{finished}/{total}</p></div>
          </div>
        </CardContent>
      </Card>
    </Link>
  );
}
