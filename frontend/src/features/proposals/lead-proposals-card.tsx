"use client";

import { useMutation, useQuery } from "@tanstack/react-query";
import { Plus } from "lucide-react";
import { useLocale, useTranslations } from "next-intl";
import { toast } from "sonner";
import { api } from "@/api/client";
import type { ProposalDetails, ProposalSummary } from "@/api/types";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Link, useRouter } from "@/i18n/navigation";
import { formatMoney } from "@/lib/utils";
import { useWorkspaceStore } from "@/stores/workspace";
import { ProposalStatusBadge } from "./status-badge";

export function LeadProposalsCard({ leadId, leadName, readOnly }: { leadId: string; leadName: string; readOnly: boolean }) {
  const t = useTranslations("proposals");
  const locale = useLocale();
  const router = useRouter();
  const ws = useWorkspaceStore((s) => s.workspaceId);
  const proposals = useQuery({
    queryKey: ["proposals", ws, "lead", leadId],
    queryFn: () => api<ProposalSummary[]>("/proposals", { query: { leadId } }),
    enabled: !!ws,
  });
  const create = useMutation({
    mutationFn: () => api<ProposalDetails>("/proposals", {
      method: "POST", body: { leadId, title: t("defaultTitle", { company: leadName }) },
    }),
    onSuccess: (p) => router.push(`/proposals/${p.proposal.id}`),
    onError: (e) => toast.error((e as Error).message),
  });

  return (
    <Card>
      <CardHeader>
        <CardTitle>{t("forLead")}</CardTitle>
        {!readOnly ? (
          <Button size="sm" variant="outline" onClick={() => create.mutate()} disabled={create.isPending}>
            <Plus /> {t("createFor")}
          </Button>
        ) : null}
      </CardHeader>
      <CardContent className="space-y-2">
        {proposals.data?.length === 0 ? <p className="text-sm text-muted-foreground">{t("empty")}</p> : null}
        {proposals.data?.map((p) => (
          <Link key={p.id} href={`/proposals/${p.id}`}
                className="flex items-center justify-between gap-2 rounded-md border px-3 py-2 text-sm hover:bg-muted">
            <span className="min-w-0">
              <span className="block truncate font-medium">{p.title}</span>
              <span className="font-mono text-xs text-muted-foreground">{p.number}</span>
            </span>
            <span className="flex shrink-0 flex-col items-end gap-0.5">
              <span className="tabular-nums">{formatMoney(p.netTotal, p.currency, locale)}</span>
              <ProposalStatusBadge status={p.status} />
            </span>
          </Link>
        ))}
      </CardContent>
    </Card>
  );
}
