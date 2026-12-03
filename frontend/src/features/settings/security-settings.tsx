"use client";

import { useInfiniteQuery, useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Copy, Download, ShieldCheck } from "lucide-react";
import { useLocale, useTranslations } from "next-intl";
import QRCode from "qrcode";
import { useEffect, useState } from "react";
import { toast } from "sonner";
import { api, ApiError, apiBlob } from "@/api/client";
import type { AuditEntry, AuditPage, SecurityStatus, TotpSetup } from "@/api/types";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Field, Input, Select } from "@/components/ui/input";
import { formatDateTime } from "@/lib/utils";
import { useWorkspaceStore } from "@/stores/workspace";

const errorMessage = (e: unknown) => (e instanceof ApiError ? e.message : (e as Error).message);

/** Label for an audit action such as "member.role_changed"; unknown actions fall back to the raw name. */
function useActionLabel() {
  const t = useTranslations("security.actions");
  return (action: string) => {
    const key = action.replace(/\./g, "_");
    return t.has(key) ? t(key as "auth_login") : action;
  };
}

export function SecurityCard() {
  const t = useTranslations("security");
  const status = useQuery({ queryKey: ["security"], queryFn: () => api<SecurityStatus>("/me/security", { workspace: false }) });
  const [codes, setCodes] = useState<string[] | null>(null);

  return (
    <Card>
      <CardHeader><CardTitle>{t("title")}</CardTitle></CardHeader>
      <CardContent className="space-y-6">
        <section className="space-y-3" aria-labelledby="twofa-heading">
          <div className="flex flex-wrap items-center gap-2">
            <h3 id="twofa-heading" className="font-medium">{t("twoFactor")}</h3>
            {status.data ? (
              <Badge tone={status.data.twoFactorEnabled ? "success" : "neutral"}>
                {status.data.twoFactorEnabled ? t("enabled") : t("disabled")}
              </Badge>
            ) : null}
          </div>
          <p className="text-sm text-muted-foreground">{t("twoFactorHint")}</p>
          {codes ? <RecoveryCodes codes={codes} onDone={() => setCodes(null)} />
            : status.data?.twoFactorEnabled ? <TwoFactorManage status={status.data} onCodes={setCodes} />
            : status.data ? <TwoFactorSetup onCodes={setCodes} /> : null}
        </section>
        <PasswordForm />
        <AccountActivity />
      </CardContent>
    </Card>
  );
}

function TwoFactorSetup({ onCodes }: { onCodes: (codes: string[]) => void }) {
  const t = useTranslations("security");
  const queryClient = useQueryClient();
  const [setup, setSetup] = useState<TotpSetup | null>(null);
  const [qr, setQr] = useState<string>();
  const [code, setCode] = useState("");
  const start = useMutation({
    mutationFn: () => api<TotpSetup>("/me/2fa/setup", { method: "POST", workspace: false }),
    onSuccess: setSetup,
    onError: (e) => toast.error(errorMessage(e)),
  });
  const enable = useMutation({
    mutationFn: () => api<{ codes: string[] }>("/me/2fa/enable", { method: "POST", workspace: false, body: { code } }),
    onSuccess: (r) => { void queryClient.invalidateQueries({ queryKey: ["security"] }); onCodes(r.codes); },
    onError: (e) => toast.error(errorMessage(e)),
  });
  useEffect(() => {
    if (!setup) return;
    let cancelled = false;
    QRCode.toDataURL(setup.otpauthUri, { margin: 1, width: 192 }).then((url) => { if (!cancelled) setQr(url); });
    return () => { cancelled = true; };
  }, [setup]);

  if (!setup) {
    return <Button onClick={() => start.mutate()} disabled={start.isPending}><ShieldCheck /> {t("enable")}</Button>;
  }
  return (
    <div className="space-y-3 rounded-md border p-4">
      <p className="text-sm">{t("scan")}</p>
      <div className="flex flex-wrap items-center gap-4">
        {/* eslint-disable-next-line @next/next/no-img-element -- generated data URL */}
        {qr ? <img src={qr} alt="QR code" width={192} height={192} className="rounded bg-white p-1" /> : <div className="size-48" />}
        <div className="space-y-1">
          <p className="text-xs text-muted-foreground">{t("secret")}</p>
          <code className="block break-all rounded bg-muted px-2 py-1 font-mono text-sm" data-testid="totp-secret">
            {setup.secret.replace(/(.{4})/g, "$1 ").trim()}
          </code>
        </div>
      </div>
      <form className="flex flex-wrap items-end gap-2" onSubmit={(e) => { e.preventDefault(); enable.mutate(); }}>
        <Field label={t("confirmCode")} htmlFor="totp-confirm">
          <Input id="totp-confirm" className="w-40" inputMode="numeric" autoComplete="one-time-code" required maxLength={7}
                 value={code} onChange={(e) => setCode(e.target.value)} />
        </Field>
        <Button type="submit" disabled={enable.isPending}>{t("confirm")}</Button>
        <Button type="button" variant="ghost" onClick={() => setSetup(null)}>{t("cancel")}</Button>
      </form>
    </div>
  );
}

function TwoFactorManage({ status, onCodes }: { status: SecurityStatus; onCodes: (codes: string[]) => void }) {
  const t = useTranslations("security");
  const queryClient = useQueryClient();
  const [mode, setMode] = useState<"none" | "disable" | "regenerate">("none");
  const [password, setPassword] = useState("");
  const [code, setCode] = useState("");
  const reset = () => { setMode("none"); setPassword(""); setCode(""); };
  const disable = useMutation({
    mutationFn: () => api("/me/2fa/disable", { method: "POST", workspace: false, body: { password, code } }),
    onSuccess: () => { reset(); void queryClient.invalidateQueries({ queryKey: ["security"] }); },
    onError: (e) => toast.error(errorMessage(e)),
  });
  const regenerate = useMutation({
    mutationFn: () => api<{ codes: string[] }>("/me/2fa/recovery-codes", { method: "POST", workspace: false, body: { code } }),
    onSuccess: (r) => { reset(); void queryClient.invalidateQueries({ queryKey: ["security"] }); onCodes(r.codes); },
    onError: (e) => toast.error(errorMessage(e)),
  });

  return (
    <div className="space-y-3">
      <p className="text-sm">{t("remaining", { count: status.recoveryCodesRemaining })}</p>
      {mode === "none" ? (
        <div className="flex flex-wrap gap-2">
          <Button variant="outline" onClick={() => setMode("regenerate")}>{t("regenerate")}</Button>
          <Button variant="outline" onClick={() => setMode("disable")}>{t("disable")}</Button>
        </div>
      ) : (
        <form className="space-y-3 rounded-md border p-4" onSubmit={(e) => {
          e.preventDefault();
          if (mode === "disable") disable.mutate();
          else regenerate.mutate();
        }}>
          <p className="text-sm text-muted-foreground">{mode === "disable" ? t("disableHint") : t("regenerateHint")}</p>
          <div className="flex flex-wrap items-end gap-2">
            {mode === "disable" ? (
              <Field label={t("password")} htmlFor="2fa-password">
                <Input id="2fa-password" type="password" autoComplete="current-password" required value={password}
                       onChange={(e) => setPassword(e.target.value)} />
              </Field>
            ) : null}
            <Field label={t("confirmCode")} htmlFor="2fa-code">
              <Input id="2fa-code" className="w-40" autoComplete="one-time-code" required maxLength={20} value={code}
                     onChange={(e) => setCode(e.target.value)} />
            </Field>
            <Button type="submit" variant={mode === "disable" ? "danger" : "default"} disabled={disable.isPending || regenerate.isPending}>
              {mode === "disable" ? t("disable") : t("regenerate")}
            </Button>
            <Button type="button" variant="ghost" onClick={reset}>{t("cancel")}</Button>
          </div>
        </form>
      )}
    </div>
  );
}

function RecoveryCodes({ codes, onDone }: { codes: string[]; onDone: () => void }) {
  const t = useTranslations("security");
  const text = codes.join("\n");
  const download = () => {
    const url = URL.createObjectURL(new Blob([`CallForge recovery codes\n\n${text}\n`], { type: "text/plain" }));
    const a = document.createElement("a");
    a.href = url;
    a.download = "callforge-recovery-codes.txt";
    a.click();
    URL.revokeObjectURL(url);
  };
  return (
    <div className="space-y-3 rounded-md border border-warning/50 bg-warning/10 p-4" role="region" aria-label={t("recoveryTitle")}>
      <h4 className="font-medium">{t("recoveryTitle")}</h4>
      <p className="text-sm">{t("recoveryIntro")}</p>
      <ul className="grid grid-cols-2 gap-1 font-mono text-sm sm:grid-cols-5">
        {codes.map((c) => <li key={c}>{c}</li>)}
      </ul>
      <div className="flex flex-wrap gap-2">
        <Button variant="outline" size="sm" onClick={async () => { await navigator.clipboard.writeText(text); toast.success(t("copied")); }}>
          <Copy /> {t("copyCodes")}
        </Button>
        <Button variant="outline" size="sm" onClick={download}><Download /> {t("downloadCodes")}</Button>
        <Button size="sm" onClick={onDone}>{t("savedCodes")}</Button>
      </div>
    </div>
  );
}

function PasswordForm() {
  const t = useTranslations("security");
  const [current, setCurrent] = useState("");
  const [next, setNext] = useState("");
  const change = useMutation({
    mutationFn: () => api("/me/password", { method: "POST", workspace: false, body: { currentPassword: current, newPassword: next } }),
    onSuccess: () => { setCurrent(""); setNext(""); toast.success(t("passwordChanged")); },
    onError: (e) => toast.error(errorMessage(e)),
  });
  return (
    <section className="space-y-3 border-t pt-5" aria-labelledby="pw-heading">
      <h3 id="pw-heading" className="font-medium">{t("changePassword")}</h3>
      <form className="flex flex-wrap items-end gap-2" onSubmit={(e) => { e.preventDefault(); change.mutate(); }}>
        <Field label={t("currentPassword")} htmlFor="pw-current">
          <Input id="pw-current" type="password" autoComplete="current-password" required value={current}
                 onChange={(e) => setCurrent(e.target.value)} />
        </Field>
        <Field label={t("newPassword")} htmlFor="pw-new">
          <Input id="pw-new" type="password" autoComplete="new-password" required minLength={10} maxLength={128} value={next}
                 onChange={(e) => setNext(e.target.value)} />
        </Field>
        <Button type="submit" variant="outline" disabled={change.isPending}>{t("changePassword")}</Button>
      </form>
    </section>
  );
}

function AccountActivity() {
  const t = useTranslations("security");
  const locale = useLocale();
  const label = useActionLabel();
  const events = useQuery({ queryKey: ["security-events"], queryFn: () => api<AuditEntry[]>("/me/security-events", { workspace: false }) });
  return (
    <section className="space-y-2 border-t pt-5" aria-labelledby="activity-heading" role="region">
      <h3 id="activity-heading" className="font-medium">{t("activity")}</h3>
      {events.data?.length === 0 ? <p className="text-sm text-muted-foreground">{t("noActivity")}</p> : null}
      <ul className="divide-y text-sm">
        {events.data?.slice(0, 10).map((e) => (
          <li key={e.id} className="flex flex-wrap justify-between gap-2 py-1.5">
            <span>{label(e.action)}</span>
            <span className="text-xs text-muted-foreground">
              {e.ip ? `${e.ip} · ` : ""}<time dateTime={e.createdAt}>{formatDateTime(e.createdAt, locale)}</time>
            </span>
          </li>
        ))}
      </ul>
    </section>
  );
}

const AUDIT_FILTERS = ["", "auth.", "member.", "workspace."];

export function AuditLogCard() {
  const t = useTranslations("security");
  const locale = useLocale();
  const label = useActionLabel();
  const ws = useWorkspaceStore((s) => s.workspaceId);
  const [filter, setFilter] = useState("");
  const pages = useInfiniteQuery({
    queryKey: ["audit", ws, filter],
    queryFn: ({ pageParam }) => api<AuditPage>("/audit-events", { query: { action: filter, page: pageParam, size: 25 } }),
    initialPageParam: 0,
    getNextPageParam: (last) => ((last.page + 1) * last.size < last.total ? last.page + 1 : undefined),
    enabled: !!ws,
  });
  const exportData = useMutation({
    mutationFn: () => apiBlob("/workspace/export"),
    onSuccess: (blob) => {
      const url = URL.createObjectURL(blob);
      const a = document.createElement("a");
      a.href = url;
      a.download = `callforge-export-${new Date().toISOString().slice(0, 10)}.zip`;
      a.click();
      URL.revokeObjectURL(url);
    },
    onError: (e) => toast.error(errorMessage(e)),
  });
  const rows = pages.data?.pages.flatMap((p) => p.items) ?? [];

  return (
    <>
      <Card>
        <CardHeader>
          <CardTitle>{t("audit")}</CardTitle>
          <Select aria-label={t("action")} value={filter} className="w-44" onChange={(e) => setFilter(e.target.value)}>
            {AUDIT_FILTERS.map((f) => <option key={f} value={f}>{f ? f.slice(0, -1) : t("allActions")}</option>)}
          </Select>
        </CardHeader>
        <CardContent className="space-y-3">
          <p className="text-sm text-muted-foreground">{t("auditHint")}</p>
          <div className="overflow-x-auto">
            <table className="w-full text-sm">
              <thead className="border-b text-left text-xs text-muted-foreground">
                <tr>
                  <th className="py-2 pr-3 font-medium">{t("when")}</th>
                  <th className="py-2 pr-3 font-medium">{t("actor")}</th>
                  <th className="py-2 pr-3 font-medium">{t("action")}</th>
                  <th className="hidden py-2 pr-3 font-medium md:table-cell">{t("details")}</th>
                  <th className="hidden py-2 font-medium lg:table-cell">{t("ip")}</th>
                </tr>
              </thead>
              <tbody className="divide-y">
                {rows.map((e) => (
                  <tr key={e.id}>
                    <td className="whitespace-nowrap py-2 pr-3 text-muted-foreground"><time dateTime={e.createdAt}>{formatDateTime(e.createdAt, locale)}</time></td>
                    <td className="py-2 pr-3">{e.actorName ?? "—"}</td>
                    <td className="py-2 pr-3">{label(e.action)}</td>
                    <td className="hidden max-w-xs truncate py-2 pr-3 font-mono text-xs text-muted-foreground md:table-cell" title={e.detail ?? ""}>{e.detail}</td>
                    <td className="hidden py-2 font-mono text-xs text-muted-foreground lg:table-cell">{e.ip}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          {rows.length === 0 && !pages.isPending ? <p className="text-sm text-muted-foreground">{t("noActivity")}</p> : null}
          {pages.hasNextPage ? (
            <Button variant="outline" size="sm" onClick={() => pages.fetchNextPage()} disabled={pages.isFetchingNextPage}>{t("loadMore")}</Button>
          ) : null}
        </CardContent>
      </Card>
      <Card>
        <CardHeader><CardTitle>{t("export")}</CardTitle></CardHeader>
        <CardContent className="space-y-3">
          <p className="text-sm text-muted-foreground">{t("exportHint")}</p>
          <Button variant="outline" onClick={() => exportData.mutate()} disabled={exportData.isPending}><Download /> {t("download")}</Button>
        </CardContent>
      </Card>
    </>
  );
}
