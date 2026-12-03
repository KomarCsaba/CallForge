"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { ArrowLeft, Copy, ExternalLink, FileDown, Plus, Send, Trash2 } from "lucide-react";
import { useLocale, useTranslations } from "next-intl";
import { useMemo, useState } from "react";
import { toast } from "sonner";
import { api, ApiError, apiBlob } from "@/api/client";
import type { DealView, ProposalDetails, ProposalDraft, ProposalItem } from "@/api/types";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Field, Input, Select, Textarea } from "@/components/ui/input";
import { Skeleton } from "@/components/ui/misc";
import { useCan } from "@/features/shared/hooks";
import { Link } from "@/i18n/navigation";
import { formatDateTime, formatMoney } from "@/lib/utils";
import { useWorkspaceStore } from "@/stores/workspace";
import { ProposalStatusBadge } from "./status-badge";
import { computeTotals } from "./totals";

const CURRENCIES = ["HUF", "EUR", "USD"];

export function ProposalEditor({ id }: { id: string }) {
  const ws = useWorkspaceStore((s) => s.workspaceId);
  const query = useQuery({
    queryKey: ["proposal", ws, id],
    queryFn: () => api<ProposalDetails>(`/proposals/${id}`),
    enabled: !!ws,
  });
  if (!query.data) return <Skeleton className="h-96" />;
  // Remount the form whenever the server copy changes, so local state starts from it.
  return <Editor key={query.data.version} details={query.data} />;
}

interface FormState {
  title: string;
  dealId: string;
  currency: string;
  draft: ProposalDraft;
}

function toForm(d: ProposalDetails): FormState {
  return { title: d.proposal.title, dealId: d.proposal.dealId ?? "", currency: d.proposal.currency, draft: d.draft };
}

const emptyItem = (vatRate: number): ProposalItem => ({ name: "", quantity: 1, unit: "", unitPrice: 0, vatRate, discountPercent: 0 });

function Editor({ details }: { details: ProposalDetails }) {
  const t = useTranslations("proposals");
  const tc = useTranslations("common");
  const locale = useLocale();
  const can = useCan();
  const ws = useWorkspaceStore((s) => s.workspaceId);
  const queryClient = useQueryClient();
  const p = details.proposal;
  const locked = p.status === "ACCEPTED" || !can.editLeads;
  const [form, setForm] = useState<FormState>(() => toForm(details));
  const initial = useMemo(() => JSON.stringify(toForm(details)), [details]);
  const dirty = JSON.stringify(form) !== initial;
  const totals = computeTotals(form.draft.items, form.draft.discountAmount);
  const money = (v: number) => formatMoney(v, form.currency, locale);

  const deals = useQuery({
    queryKey: ["deals", ws, "lead", p.leadId],
    queryFn: () => api<DealView[]>(`/leads/${p.leadId}/deals`),
    enabled: !!ws,
  });

  const setDraft = (patch: Partial<ProposalDraft>) => setForm((f) => ({ ...f, draft: { ...f.draft, ...patch } }));
  const setItem = (idx: number, patch: Partial<ProposalItem>) =>
    setDraft({ items: form.draft.items.map((it, i) => (i === idx ? { ...it, ...patch } : it)) });

  const onError = (e: unknown) =>
    toast.error(e instanceof ApiError && e.status === 409 ? t("conflict") : (e as Error).message);
  const refresh = (d: ProposalDetails) => {
    queryClient.setQueryData(["proposal", ws, p.id], d);
    void queryClient.invalidateQueries({ queryKey: ["proposals"] });
  };
  const saveRequest = () => api<ProposalDetails>(`/proposals/${p.id}`, {
    method: "PUT",
    body: {
      title: form.title, dealId: form.dealId || undefined, currency: form.currency,
      draft: { ...form.draft, validUntil: form.draft.validUntil || undefined }, version: details.version,
    },
  });
  const save = useMutation({ mutationFn: saveRequest, onSuccess: (d) => { refresh(d); toast.success(tc("saved")); }, onError });
  const send = useMutation({
    mutationFn: async () => {
      if (dirty) await saveRequest();
      return api<ProposalDetails>(`/proposals/${p.id}/send`, { method: "POST" });
    },
    onSuccess: (d) => { refresh(d); toast.success(t("status.SENT")); },
    onError,
  });
  const preview = useMutation({
    mutationFn: (version?: number) => apiBlob(`/proposals/${p.id}/pdf`, { query: { version } }),
    onSuccess: (blob) => {
      const url = URL.createObjectURL(blob);
      window.open(url, "_blank", "noopener");
      setTimeout(() => URL.revokeObjectURL(url), 60_000);
    },
    onError,
  });

  const publicUrl = typeof window === "undefined" ? details.publicPath
    : `${window.location.origin}/${locale}${details.publicPath}`;
  const copyLink = async () => {
    await navigator.clipboard.writeText(publicUrl);
    toast.success(t("copied"));
  };

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex min-w-0 items-center gap-3">
          <Button asChild variant="ghost" size="icon" aria-label={t("back")}>
            <Link href="/proposals"><ArrowLeft /></Link>
          </Button>
          <div className="min-w-0">
            <h1 className="truncate text-xl font-semibold tracking-tight">{form.title || p.number}</h1>
            <p className="text-sm text-muted-foreground">
              <span className="font-mono">{p.number}</span> · <Link href={`/leads/${p.leadId}`} className="hover:underline">{p.companyName}</Link>
            </p>
          </div>
          <ProposalStatusBadge status={p.status} />
        </div>
        <div className="flex flex-wrap items-center gap-2">
          {dirty ? <span className="text-xs text-muted-foreground" role="status">{t("unsaved")}</span> : null}
          <Button variant="outline" onClick={() => preview.mutate(undefined)} disabled={preview.isPending}><FileDown /> {t("previewPdf")}</Button>
          {!locked ? (
            <>
              <Button variant="outline" onClick={() => save.mutate()} disabled={!dirty || save.isPending}>{t("saveDraft")}</Button>
              <Button onClick={() => send.mutate()} disabled={send.isPending || form.draft.items.length === 0}>
                <Send /> {p.currentVersion > 0 ? t("resend") : t("send")}
              </Button>
            </>
          ) : null}
        </div>
      </div>

      {p.status === "ACCEPTED" ? (
        <p className="rounded-md border border-success/40 bg-success/10 px-4 py-3 text-sm" role="status">
          {t("acceptedBy", { name: details.decisionName ?? "", version: details.decidedVersion ?? p.currentVersion })} · {t("locked")}
        </p>
      ) : p.status === "REJECTED" ? (
        <p className="rounded-md border border-danger/40 bg-danger/10 px-4 py-3 text-sm" role="status">
          {t("rejectedBy", { name: details.decisionName ?? "" })}{details.decisionNote ? ` – ${details.decisionNote}` : ""}
        </p>
      ) : null}

      <div className="grid gap-5 xl:grid-cols-[1fr_22rem]">
        <div className="min-w-0 space-y-5">
          <Card>
            <CardContent className="grid gap-4 sm:grid-cols-2">
              <div className="sm:col-span-2">
                <Field label={t("proposalTitle")} htmlFor="p-title">
                  <Input id="p-title" value={form.title} disabled={locked} maxLength={200}
                         onChange={(e) => setForm({ ...form, title: e.target.value })} />
                </Field>
              </div>
              <Field label={t("deal")} htmlFor="p-deal">
                <Select id="p-deal" value={form.dealId} disabled={locked} onChange={(e) => setForm({ ...form, dealId: e.target.value })}>
                  <option value="">{t("noDeal")}</option>
                  {deals.data?.map((d) => <option key={d.id} value={d.id}>{d.title}</option>)}
                </Select>
              </Field>
              <div className="grid grid-cols-2 gap-4">
                <Field label={t("currency")} htmlFor="p-currency">
                  <Select id="p-currency" value={form.currency} disabled={locked} onChange={(e) => setForm({ ...form, currency: e.target.value })}>
                    {[...new Set([form.currency, ...CURRENCIES])].map((c) => <option key={c}>{c}</option>)}
                  </Select>
                </Field>
                <Field label={t("validUntil")} htmlFor="p-valid">
                  <Input id="p-valid" type="date" value={form.draft.validUntil ?? ""} disabled={locked}
                         onChange={(e) => setDraft({ validUntil: e.target.value || undefined })} />
                </Field>
              </div>
              <div className="sm:col-span-2">
                <Field label={t("intro")} htmlFor="p-intro">
                  <Textarea id="p-intro" rows={3} value={form.draft.intro ?? ""} disabled={locked}
                            onChange={(e) => setDraft({ intro: e.target.value })} />
                </Field>
              </div>
            </CardContent>
          </Card>

          <Card>
            <CardHeader><CardTitle>{t("items")}</CardTitle></CardHeader>
            <CardContent className="space-y-3">
              <ul className="space-y-3">
                {form.draft.items.map((it, idx) => (
                  <li key={idx} className="grid gap-2 rounded-md border p-3 sm:grid-cols-12" aria-label={`${t("items")} ${idx + 1}`}>
                    <Input className="sm:col-span-5" aria-label={t("itemName")} placeholder={t("itemName")} value={it.name}
                           disabled={locked} required onChange={(e) => setItem(idx, { name: e.target.value })} />
                    <Input className="sm:col-span-7" aria-label={t("itemDescription")} placeholder={t("itemDescription")}
                           value={it.description ?? ""} disabled={locked} onChange={(e) => setItem(idx, { description: e.target.value })} />
                    <NumberField className="sm:col-span-2" label={t("quantity")} value={it.quantity} disabled={locked}
                                 onChange={(v) => setItem(idx, { quantity: v })} />
                    <label className="space-y-1 sm:col-span-2">
                      <span className="text-xs text-muted-foreground">{t("unit")}</span>
                      <Input value={it.unit ?? ""} disabled={locked} onChange={(e) => setItem(idx, { unit: e.target.value })} />
                    </label>
                    <NumberField className="sm:col-span-3" label={t("unitPrice")} value={it.unitPrice} disabled={locked}
                                 onChange={(v) => setItem(idx, { unitPrice: v })} />
                    <NumberField className="sm:col-span-2" label={t("vatRate")} value={it.vatRate} disabled={locked}
                                 onChange={(v) => setItem(idx, { vatRate: v })} />
                    <NumberField className="sm:col-span-2" label={t("discountPercent")} value={it.discountPercent ?? 0}
                                 disabled={locked} onChange={(v) => setItem(idx, { discountPercent: v })} />
                    <div className="flex items-end justify-between gap-2 sm:col-span-1 sm:justify-end">
                      <span className="text-sm tabular-nums sm:hidden">{money(totals.lines[idx]?.net ?? 0)}</span>
                      {!locked ? (
                        <Button variant="ghost" size="icon" aria-label={`${t("removeItem")}: ${it.name}`}
                                onClick={() => setDraft({ items: form.draft.items.filter((_, i) => i !== idx) })}><Trash2 /></Button>
                      ) : null}
                    </div>
                    <p className="hidden text-right text-sm tabular-nums sm:col-span-12 sm:block">
                      <span className="text-muted-foreground">{t("lineNet")}: </span>{money(totals.lines[idx]?.net ?? 0)}
                    </p>
                  </li>
                ))}
              </ul>
              {!locked ? (
                <Button variant="outline" onClick={() => setDraft({ items: [...form.draft.items, emptyItem(form.draft.items.at(-1)?.vatRate ?? 27)] })}>
                  <Plus /> {t("addItem")}
                </Button>
              ) : null}
              <div className="max-w-xs">
                <NumberField label={t("discountAmount")} value={form.draft.discountAmount ?? 0} disabled={locked}
                             onChange={(v) => setDraft({ discountAmount: v || undefined })} />
              </div>
            </CardContent>
          </Card>

          <Card>
            <CardContent>
              <Field label={t("terms")} htmlFor="p-terms">
                <Textarea id="p-terms" rows={4} value={form.draft.terms ?? ""} disabled={locked}
                          onChange={(e) => setDraft({ terms: e.target.value })} />
              </Field>
            </CardContent>
          </Card>
        </div>

        <div className="space-y-5">
          <Card>
            <CardContent>
              <dl className="space-y-1.5 text-sm" aria-live="polite">
                <Row label={t("subtotal")} value={money(totals.subtotal)} />
                {totals.discount > 0 ? <Row label={t("discount")} value={`−${money(totals.discount)}`} /> : null}
                <Row label={t("netTotal")} value={money(totals.net)} strong />
                {totals.vat.map((v) => <Row key={v.rate} label={`${t("vat")} ${v.rate}%`} value={money(v.vat)} />)}
                <div className="border-t pt-1.5"><Row label={t("grossTotal")} value={money(totals.gross)} strong /></div>
              </dl>
              {!locked ? <p className="mt-3 text-xs text-muted-foreground">{t("sendHint")}</p> : null}
            </CardContent>
          </Card>

          {p.currentVersion > 0 ? (
            <Card>
              <CardHeader><CardTitle>{t("publicLink")}</CardTitle></CardHeader>
              <CardContent className="space-y-2">
                <Input readOnly value={publicUrl} aria-label={t("publicLink")} onFocus={(e) => e.target.select()} />
                <div className="flex gap-2">
                  <Button size="sm" variant="outline" onClick={copyLink}><Copy /> {t("copyLink")}</Button>
                  <Button size="sm" variant="ghost" asChild>
                    <a href={publicUrl} target="_blank" rel="noopener noreferrer"><ExternalLink /> {t("publicLink")}</a>
                  </Button>
                </div>
              </CardContent>
            </Card>
          ) : null}

          {details.versions.length > 0 ? (
            <Card>
              <CardHeader><CardTitle>{t("versions")}</CardTitle></CardHeader>
              <CardContent>
                <ul className="divide-y text-sm">
                  {details.versions.map((v) => (
                    <li key={v.versionNo} className="flex items-center justify-between gap-2 py-2">
                      <span>
                        <span className="font-medium">v{v.versionNo}</span>{" "}
                        <span className="text-muted-foreground">{formatDateTime(v.createdAt, locale)}</span>
                        <span className="block tabular-nums text-xs text-muted-foreground">{formatMoney(v.netTotal, p.currency, locale)}</span>
                      </span>
                      <Button size="sm" variant="ghost" aria-label={`${t("pdf")} v${v.versionNo}`}
                              onClick={() => preview.mutate(v.versionNo)}><FileDown /> {t("pdf")}</Button>
                    </li>
                  ))}
                </ul>
              </CardContent>
            </Card>
          ) : null}

          <Card>
            <CardHeader><CardTitle>{t("events")}</CardTitle></CardHeader>
            <CardContent>
              <ol className="space-y-2 text-sm">
                {details.events.map((e, i) => (
                  <li key={i} className="flex justify-between gap-2">
                    <span>
                      {t.has(`event.${e.type}`) ? t(`event.${e.type}` as "event.CREATED") : e.type}
                      {e.versionNo ? <span className="text-muted-foreground"> · v{e.versionNo}</span> : null}
                    </span>
                    <time className="shrink-0 text-xs text-muted-foreground" dateTime={e.createdAt}>{formatDateTime(e.createdAt, locale)}</time>
                  </li>
                ))}
              </ol>
            </CardContent>
          </Card>
        </div>
      </div>
    </div>
  );
}

function Row({ label, value, strong }: { label: string; value: string; strong?: boolean }) {
  return (
    <div className={`flex justify-between gap-3 ${strong ? "font-semibold" : ""}`}>
      <dt className={strong ? "" : "text-muted-foreground"}>{label}</dt>
      <dd className="tabular-nums">{value}</dd>
    </div>
  );
}

function NumberField({ label, value, onChange, disabled, className }: {
  label: string; value: number; onChange: (v: number) => void; disabled?: boolean; className?: string;
}) {
  return (
    <label className={`space-y-1 ${className ?? ""}`}>
      <span className="text-xs text-muted-foreground">{label}</span>
      <Input type="number" inputMode="decimal" step="any" min={0} value={Number.isFinite(value) ? value : ""} disabled={disabled}
             onChange={(e) => onChange(e.target.value === "" ? 0 : Number(e.target.value))} />
    </label>
  );
}
