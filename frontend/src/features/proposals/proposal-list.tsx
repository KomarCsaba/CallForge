"use client";

import { useQuery } from "@tanstack/react-query";
import { FileSignature } from "lucide-react";
import { useLocale, useTranslations } from "next-intl";
import { useState } from "react";
import { api } from "@/api/client";
import type { ProposalStatus, ProposalSummary } from "@/api/types";
import { PROPOSAL_STATUSES } from "@/api/types";
import { Card } from "@/components/ui/card";
import { Select } from "@/components/ui/input";
import { EmptyState, PageHeader, Skeleton } from "@/components/ui/misc";
import { Link } from "@/i18n/navigation";
import { formatDate, formatMoney } from "@/lib/utils";
import { useWorkspaceStore } from "@/stores/workspace";
import { ProposalStatusBadge } from "./status-badge";

export function ProposalList() {
  const t = useTranslations("proposals");
  const locale = useLocale();
  const ws = useWorkspaceStore((s) => s.workspaceId);
  const [status, setStatus] = useState<ProposalStatus | "">("");
  const proposals = useQuery({
    queryKey: ["proposals", ws, status],
    queryFn: () => api<ProposalSummary[]>("/proposals", { query: { status } }),
    enabled: !!ws,
  });

  return (
    <div className="space-y-5">
      <PageHeader title={t("title")}>
        <Select aria-label={t("allStatuses")} value={status} className="w-44"
                onChange={(e) => setStatus(e.target.value as ProposalStatus | "")}>
          <option value="">{t("allStatuses")}</option>
          {PROPOSAL_STATUSES.map((s) => <option key={s} value={s}>{t(`status.${s}`)}</option>)}
        </Select>
      </PageHeader>
      {proposals.isPending ? <Skeleton className="h-40" /> : proposals.data?.length === 0 ? (
        <Card><EmptyState icon={<FileSignature />} title={t("empty")} /></Card>
      ) : (
        <Card className="overflow-x-auto">
          <table className="w-full text-sm">
            <thead className="border-b text-left text-xs text-muted-foreground">
              <tr>
                <th className="px-4 py-2 font-medium">{t("number")}</th>
                <th className="px-4 py-2 font-medium">{t("proposalTitle")}</th>
                <th className="px-4 py-2 font-medium">{t("customer")}</th>
                <th className="px-4 py-2 font-medium">{t("statusLabel")}</th>
                <th className="px-4 py-2 text-right font-medium">{t("net")}</th>
                <th className="hidden px-4 py-2 font-medium md:table-cell">{t("created")}</th>
              </tr>
            </thead>
            <tbody className="divide-y">
              {proposals.data?.map((p) => (
                <tr key={p.id} className="hover:bg-muted/50">
                  <td className="px-4 py-2 font-mono text-xs">{p.number}</td>
                  <td className="px-4 py-2"><Link href={`/proposals/${p.id}`} className="font-medium hover:underline">{p.title}</Link></td>
                  <td className="px-4 py-2">{p.companyName}</td>
                  <td className="px-4 py-2"><ProposalStatusBadge status={p.status} /></td>
                  <td className="px-4 py-2 text-right tabular-nums">{formatMoney(p.netTotal, p.currency, locale)}</td>
                  <td className="hidden px-4 py-2 text-muted-foreground md:table-cell">{formatDate(p.createdAt, locale)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </Card>
      )}
    </div>
  );
}
