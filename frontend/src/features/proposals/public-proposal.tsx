"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Check, FileDown, X } from "lucide-react";
import { useTranslations } from "next-intl";
import { useState } from "react";
import { api, ApiError } from "@/api/client";
import type { ProposalSnapshot, PublicProposal } from "@/api/types";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Field, Input, Textarea } from "@/components/ui/input";
import { Skeleton } from "@/components/ui/misc";
import { formatDate, formatMoney } from "@/lib/utils";

/** The customer-facing page behind a proposal's capability link. No session, no workspace. */
export function PublicProposalView({ token }: { token: string }) {
  const t = useTranslations("publicProposal");
  const base = `/public/proposals/${encodeURIComponent(token)}`;
  const query = useQuery({
    queryKey: ["public-proposal", token],
    queryFn: () => api<PublicProposal>(base, { workspace: false }),
    retry: (count, e) => !(e instanceof ApiError && e.status === 404) && count < 2,
    refetchOnWindowFocus: false,
  });

  return (
    <main className="mx-auto max-w-3xl px-4 py-8 sm:py-12">
      {query.isPending ? <Skeleton className="h-96" /> : !query.data ? (
        <Card><CardContent><p role="alert" className="py-10 text-center text-sm text-muted-foreground">{t("notFound")}</p></CardContent></Card>
      ) : (
        <ProposalDocument data={query.data} pdfHref={`/api/v1${base}/pdf`} base={base} />
      )}
    </main>
  );
}

function ProposalDocument({ data, pdfHref, base }: { data: PublicProposal; pdfHref: string; base: string }) {
  const t = useTranslations("publicProposal");
  const s = data.snapshot;
  const locale = s.locale;
  const money = (v: number) => formatMoney(v, s.currency, locale);
  const accent = s.accentColor ?? undefined;

  return (
    <div className="space-y-6">
      <Card className="overflow-hidden">
        <div className="h-1.5" style={{ background: accent ?? "var(--color-primary)" }} />
        <CardContent className="space-y-6 pt-6">
          <header className="flex flex-wrap items-start justify-between gap-4">
            <div>
              <p className="font-mono text-xs text-muted-foreground">{s.number} · v{s.versionNo}</p>
              <h1 className="text-2xl font-semibold tracking-tight">{s.title}</h1>
              {s.validUntil ? <p className="text-sm text-muted-foreground">{t("validUntil", { date: formatDate(s.validUntil, locale) })}</p> : null}
            </div>
            <Button asChild variant="outline"><a href={pdfHref}><FileDown /> {t("download")}</a></Button>
          </header>

          <div className="grid gap-4 sm:grid-cols-2">
            <PartyBlock title={t("from")} party={s.issuer} />
            <PartyBlock title={t("to")} party={s.customer} />
          </div>

          {s.intro ? <p className="whitespace-pre-line text-sm">{s.intro}</p> : null}
          <ItemsTable snapshot={s} money={money} />
          {s.terms ? <p className="whitespace-pre-line text-sm text-muted-foreground">{s.terms}</p> : null}
          {s.footerText ? <p className="border-t pt-4 text-xs text-muted-foreground">{s.footerText}</p> : null}
        </CardContent>
      </Card>

      <DecisionCard data={data} base={base} />
    </div>
  );
}

function PartyBlock({ title, party }: { title: string; party: ProposalSnapshot["issuer"] }) {
  const lines = [party.name, party.contactName, party.address, party.taxNumber, party.email, party.phone, party.website].filter(Boolean);
  return (
    <div className="rounded-md bg-muted/50 p-3 text-sm">
      <p className="mb-1 text-xs font-medium uppercase tracking-wide text-muted-foreground">{title}</p>
      {lines.map((l, i) => <p key={i} className={i === 0 ? "font-medium" : ""}>{l}</p>)}
    </div>
  );
}

function ItemsTable({ snapshot: s, money }: { snapshot: ProposalSnapshot; money: (v: number) => string }) {
  const t = useTranslations("proposals");
  const tot = s.totals;
  return (
    <div className="overflow-x-auto">
      <table className="w-full text-sm">
        <thead className="border-b text-left text-xs text-muted-foreground">
          <tr>
            <th className="py-2 pr-3 font-medium">{t("itemName")}</th>
            <th className="py-2 pr-3 text-right font-medium">{t("quantity")}</th>
            <th className="py-2 pr-3 text-right font-medium">{t("unitPrice")}</th>
            <th className="py-2 pr-3 text-right font-medium">{t("vatRate")}</th>
            <th className="py-2 text-right font-medium">{t("lineNet")}</th>
          </tr>
        </thead>
        <tbody className="divide-y">
          {tot.lines.map((l, i) => (
            <tr key={i}>
              <td className="py-2 pr-3">
                <span className="font-medium">{l.item.name}</span>
                {l.item.description ? <span className="block text-xs text-muted-foreground">{l.item.description}</span> : null}
                {l.item.discountPercent ? <span className="block text-xs text-muted-foreground">−{l.item.discountPercent}%</span> : null}
              </td>
              <td className="py-2 pr-3 text-right tabular-nums">{l.item.quantity} {l.item.unit}</td>
              <td className="py-2 pr-3 text-right tabular-nums">{money(l.item.unitPrice)}</td>
              <td className="py-2 pr-3 text-right tabular-nums">{l.item.vatRate}%</td>
              <td className="py-2 text-right tabular-nums">{money(l.net)}</td>
            </tr>
          ))}
        </tbody>
      </table>
      <dl className="ml-auto mt-4 max-w-xs space-y-1 text-sm">
        <div className="flex justify-between"><dt className="text-muted-foreground">{t("subtotal")}</dt><dd className="tabular-nums">{money(tot.subtotal)}</dd></div>
        {tot.discount > 0 ? <div className="flex justify-between"><dt className="text-muted-foreground">{t("discount")}</dt><dd className="tabular-nums">−{money(tot.discount)}</dd></div> : null}
        <div className="flex justify-between font-medium"><dt>{t("netTotal")}</dt><dd className="tabular-nums">{money(tot.net)}</dd></div>
        {tot.vat.map((v) => (
          <div key={v.rate} className="flex justify-between"><dt className="text-muted-foreground">{t("vat")} {v.rate}%</dt><dd className="tabular-nums">{money(v.vat)}</dd></div>
        ))}
        <div className="flex justify-between border-t pt-1 text-base font-semibold"><dt>{t("grossTotal")}</dt><dd className="tabular-nums">{money(tot.gross)}</dd></div>
      </dl>
    </div>
  );
}

function DecisionCard({ data, base }: { data: PublicProposal; base: string }) {
  const t = useTranslations("publicProposal");
  const queryClient = useQueryClient();
  const [name, setName] = useState("");
  const [note, setNote] = useState("");
  const [confirmed, setConfirmed] = useState(false);
  const [error, setError] = useState<string>();
  const decide = useMutation({
    mutationFn: (kind: "accept" | "reject") => api<PublicProposal>(`${base}/${kind}`, {
      method: "POST", workspace: false, body: { versionNo: data.snapshot.versionNo, name, note: note || undefined },
    }),
    onSuccess: (d) => queryClient.setQueryData(["public-proposal", decodeURIComponent(base.split("/").pop()!)], d),
    onError: (e) => setError((e as Error).message),
  });

  if (data.status === "ACCEPTED") {
    return <Banner tone="success">{t("accepted", { name: data.decisionName ?? "" })}</Banner>;
  }
  if (data.status === "REJECTED") return <Banner tone="danger">{t("rejected")}</Banner>;
  if (data.expired) return <Banner tone="danger">{t("expired")}</Banner>;
  if (!data.canDecide) return null;

  return (
    <Card>
      <CardHeader><CardTitle>{t("decide")}</CardTitle></CardHeader>
      <CardContent>
        <form className="space-y-4" onSubmit={(e) => { e.preventDefault(); setError(undefined); decide.mutate("accept"); }}>
          <Field label={t("name")} htmlFor="d-name">
            <Input id="d-name" required maxLength={120} autoComplete="name" value={name} onChange={(e) => setName(e.target.value)} />
          </Field>
          <Field label={t("note")} htmlFor="d-note">
            <Textarea id="d-note" rows={2} maxLength={2000} value={note} onChange={(e) => setNote(e.target.value)} />
          </Field>
          <label className="flex items-start gap-2 text-sm">
            <input type="checkbox" className="mt-0.5 size-4" checked={confirmed} onChange={(e) => setConfirmed(e.target.checked)} />
            <span>{t("confirm", { version: data.snapshot.versionNo })}</span>
          </label>
          {error ? <p role="alert" className="text-sm text-danger">{error}</p> : null}
          <div className="flex flex-wrap gap-2">
            <Button type="submit" disabled={!confirmed || !name.trim() || decide.isPending}><Check /> {t("accept")}</Button>
            <Button type="button" variant="outline" disabled={!name.trim() || decide.isPending}
                    onClick={() => { setError(undefined); decide.mutate("reject"); }}><X /> {t("reject")}</Button>
          </div>
        </form>
      </CardContent>
    </Card>
  );
}

function Banner({ tone, children }: { tone: "success" | "danger"; children: React.ReactNode }) {
  const cls = tone === "success" ? "border-success/40 bg-success/10" : "border-danger/40 bg-danger/10";
  return <p role="status" className={`rounded-md border px-4 py-3 text-sm ${cls}`}>{children}</p>;
}
