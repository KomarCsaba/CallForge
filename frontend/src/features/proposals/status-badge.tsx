"use client";

import { useTranslations } from "next-intl";
import type { ProposalStatus } from "@/api/types";
import { Badge } from "@/components/ui/badge";

const TONE = { DRAFT: "neutral", SENT: "primary", VIEWED: "warning", ACCEPTED: "success", REJECTED: "danger" } as const;

export function ProposalStatusBadge({ status }: { status: ProposalStatus }) {
  const t = useTranslations("proposals.status");
  return <Badge tone={TONE[status]}>{t(status)}</Badge>;
}
