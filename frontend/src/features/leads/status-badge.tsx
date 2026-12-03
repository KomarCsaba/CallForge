"use client";

import { useTranslations } from "next-intl";
import type { LeadStatus } from "@/api/types";
import { Badge } from "@/components/ui/badge";

const TONES: Record<LeadStatus, "neutral" | "primary" | "success" | "warning" | "danger"> = {
  NEW: "neutral",
  ATTEMPTED: "neutral",
  CONTACTED: "primary",
  INTERESTED: "warning",
  PROPOSAL_REQUESTED: "warning",
  WON: "success",
  LOST: "danger",
  DISQUALIFIED: "danger",
};

export function StatusBadge({ status, doNotContact }: { status: LeadStatus; doNotContact?: boolean }) {
  const t = useTranslations("status");
  const tl = useTranslations("leads");
  return (
    <span className="inline-flex items-center gap-1">
      <Badge tone={TONES[status]}>{t(status)}</Badge>
      {doNotContact ? <Badge tone="danger" title={tl("doNotContact")}>⛔</Badge> : null}
    </span>
  );
}
