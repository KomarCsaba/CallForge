"use client";

import { useMutation, useQuery } from "@tanstack/react-query";
import { Check, CreditCard, ExternalLink } from "lucide-react";
import { useLocale, useTranslations } from "next-intl";
import { useEffect } from "react";
import { toast } from "sonner";
import { api } from "@/api/client";
import type { BillingOverview, BillingPlan, BillingRedirect } from "@/api/types";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { useCan } from "@/features/shared/hooks";
import { formatDate } from "@/lib/utils";
import { useWorkspaceStore } from "@/stores/workspace";

const STATUS_TONE = { NONE: "neutral", TRIALING: "primary", ACTIVE: "success", PAST_DUE: "danger", CANCELED: "neutral", INCOMPLETE: "warning" } as const;

function Meter({ label, used, max }: { label: string; used: number; max?: number | null }) {
  const t = useTranslations("billing");
  const pct = max ? Math.min(100, Math.round((used / max) * 100)) : 0;
  return (
    <div className="space-y-1">
      <div className="flex justify-between text-sm">
        <span>{label}</span>
        <span className="tabular-nums text-muted-foreground">{max ? `${used} / ${max}` : t("unlimitedUsage", { used })}</span>
      </div>
      {max ? (
        <div className="h-2 rounded-full bg-muted" role="progressbar" aria-label={label} aria-valuenow={used} aria-valuemin={0} aria-valuemax={max}>
          <div className={`h-2 rounded-full ${max && used > max ? "bg-danger" : pct >= 80 ? "bg-warning" : "bg-primary"}`} style={{ width: `${pct}%` }} />
        </div>
      ) : null}
    </div>
  );
}

/** Subscription plan, usage against its limits, and upgrades through Stripe. Hidden when billing is not configured. */
export function BillingCard() {
  const t = useTranslations("billing");
  const locale = useLocale();
  const ws = useWorkspaceStore((s) => s.workspaceId);
  const can = useCan();
  const overview = useQuery({ queryKey: ["billing", ws], queryFn: () => api<BillingOverview>("/billing"), enabled: !!ws });
  const redirect = (r: BillingRedirect) => { window.location.assign(r.url); };
  const checkout = useMutation({
    mutationFn: (plan: BillingPlan) => api<BillingRedirect>("/billing/checkout", { method: "POST", body: { plan } }),
    onSuccess: redirect,
    onError: (e) => toast.error((e as Error).message),
  });
  const portal = useMutation({
    mutationFn: () => api<BillingRedirect>("/billing/portal", { method: "POST" }),
    onSuccess: redirect,
    onError: (e) => toast.error((e as Error).message),
  });

  // Back from Stripe Checkout (?billing=success|cancelled). The webhook may arrive a moment later.
  useEffect(() => {
    const result = new URLSearchParams(window.location.search).get("billing");
    if (!result) return;
    if (result === "success") toast.success(t("checkoutSuccess"));
    window.history.replaceState(null, "", window.location.pathname + window.location.hash);
  }, [t]);

  const o = overview.data;
  if (!o?.enabled) return null;
  const price = (cents: number) => new Intl.NumberFormat(locale, { style: "currency", currency: "USD", maximumFractionDigits: 0 }).format(cents / 100);

  return (
    <Card id="billing">
      <CardHeader>
        <CardTitle className="flex items-center gap-2"><CreditCard className="size-4" /> {t("title")}</CardTitle>
        {can.manageBilling && o.hasCustomer ? (
          <Button size="sm" variant="outline" onClick={() => portal.mutate()} disabled={portal.isPending}>
            <ExternalLink /> {t("manage")}
          </Button>
        ) : null}
      </CardHeader>
      <CardContent className="space-y-4">
        <div className="flex flex-wrap items-center gap-2 text-sm">
          <span>{t("currentPlan")}</span>
          <Badge tone="primary" data-testid="current-plan">{t(`plans.${o.plan}`)}</Badge>
          {o.status !== "NONE" ? <Badge tone={STATUS_TONE[o.status]}>{t(`status.${o.status}`)}</Badge> : null}
          {o.status === "TRIALING" && o.trialEndsAt ? <span className="text-muted-foreground">{t("trialEnds", { date: formatDate(o.trialEndsAt, locale) })}</span> : null}
          {o.cancelAtPeriodEnd && o.currentPeriodEnd ? <span className="text-muted-foreground">{t("endsOn", { date: formatDate(o.currentPeriodEnd, locale) })}</span> : null}
        </div>
        {o.status === "PAST_DUE" ? <p role="alert" className="rounded-md bg-danger/10 p-3 text-sm text-danger">{t("pastDue")}</p> : null}
        {!o.enforced ? <p className="text-sm text-muted-foreground">{t("exempt")}</p> : (
          <div className="grid gap-3 sm:grid-cols-2">
            <Meter label={t("leads")} used={o.usage.leads} max={o.usage.maxLeads} />
            <Meter label={t("members")} used={o.usage.members} max={o.usage.maxMembers} />
          </div>
        )}
        <div className="grid gap-3 md:grid-cols-3">
          {o.plans.map((p) => {
            const current = p.plan === o.plan;
            return (
              <div key={p.plan} className={`flex flex-col rounded-lg border p-4 ${current ? "border-primary" : ""}`} data-testid={`plan-${p.plan}`}>
                <div className="font-semibold">{t(`plans.${p.plan}`)}</div>
                <div className="mt-1 text-2xl font-semibold tabular-nums">{price(p.monthlyPriceCents)}<span className="text-sm font-normal text-muted-foreground"> {t("perMonth")}</span></div>
                <ul className="my-3 flex-1 space-y-1 text-sm">
                  <li className="flex gap-2"><Check className="size-4 shrink-0 text-success" />{p.maxLeads ? t("leadLimit", { count: p.maxLeads }) : t("unlimitedLeads")}</li>
                  <li className="flex gap-2"><Check className="size-4 shrink-0 text-success" />{t("seats", { count: p.maxMembers })}</li>
                  {p.features.length ? (
                    <li className="flex gap-2"><Check className="size-4 shrink-0 text-success" />{t("paidFeatures")}</li>
                  ) : <li className="text-muted-foreground">{t("coreFeatures")}</li>}
                </ul>
                {current ? <Button variant="outline" disabled>{t("current")}</Button>
                  : p.plan === "FREE" ? (o.hasCustomer && can.manageBilling ? <Button variant="outline" onClick={() => portal.mutate()}>{t("downgrade")}</Button> : null)
                  : can.manageBilling ? (
                    <Button onClick={() => checkout.mutate(p.plan)} disabled={checkout.isPending}>
                      {o.plan === "FREE" && o.trialAvailable ? t("startTrial") : t("choose")}
                    </Button>
                  ) : null}
              </div>
            );
          })}
        </div>
        {!can.manageBilling ? <p className="text-xs text-muted-foreground">{t("ownerOnly")}</p> : null}
      </CardContent>
    </Card>
  );
}
