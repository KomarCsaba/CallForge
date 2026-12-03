"use client";

import { useFormatter, useTranslations } from "next-intl";
import type { NotificationView } from "@/api/types";

/** Renders a notification's text in the user's language from its type and params. */
export function useNotificationText() {
  const t = useTranslations("notifications.types");
  const tRole = useTranslations("roles");
  const format = useFormatter();
  return (n: NotificationView): string => {
    const p = n.params as Record<string, string | number | undefined>;
    const when = typeof p.dueAt === "string" ? format.dateTime(new Date(p.dueAt), { dateStyle: "medium", timeStyle: "short" }) : "";
    switch (n.type) {
      case "TASK_ASSIGNED": return t("TASK_ASSIGNED", { by: String(p.by ?? ""), title: String(p.title ?? ""), when });
      case "TASK_DUE": return t("TASK_DUE", { title: String(p.title ?? ""), when });
      case "LEADS_ASSIGNED":
        return p.company ? t("LEAD_ASSIGNED", { by: String(p.by ?? ""), company: String(p.company) })
          : t("LEADS_ASSIGNED", { by: String(p.by ?? ""), count: Number(p.count ?? 0) });
      case "PROPOSAL_VIEWED":
      case "PROPOSAL_ACCEPTED":
      case "PROPOSAL_REJECTED":
        return t(n.type, { number: String(p.number ?? ""), title: String(p.title ?? "") });
      case "MEMBER_ADDED": {
        const role = String(p.role ?? "");
        return t("MEMBER_ADDED", { by: String(p.by ?? ""), workspace: String(p.workspace ?? ""),
          role: tRole.has(role) ? tRole(role as "OWNER") : role });
      }
      case "EMAIL_REPLY": return t("EMAIL_REPLY", { company: String(p.company ?? ""), from: String(p.from ?? "") });
      case "BILLING_PAYMENT_FAILED": return t("BILLING_PAYMENT_FAILED");
      case "AUTOMATION": return t("AUTOMATION", { rule: String(p.rule ?? ""), message: String(p.message ?? "") });
      default: return n.type;
    }
  };
}
