"use client";

import { useMutation, useQueryClient } from "@tanstack/react-query";
import { Trash2 } from "lucide-react";
import { useTranslations } from "next-intl";
import { useState } from "react";
import { toast } from "sonner";
import { api } from "@/api/client";
import type { MemberSummary, OutcomeView, WorkspaceRole } from "@/api/types";
import { ROLES } from "@/api/types";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Field, Input, Select } from "@/components/ui/input";
import { PageHeader } from "@/components/ui/misc";
import { PipelineSettingsCard } from "@/features/pipeline/pipeline-settings";
import { EmailSettingsCard } from "@/features/email/email-settings";
import { BillingCard } from "@/features/billing/billing-card";
import { BrandingCard } from "@/features/proposals/branding-card";
import { AuditLogCard, SecurityCard } from "./security-settings";
import { useCan, useCurrentWorkspace, useFeatures, useMe, useMembers, useOutcomes } from "@/features/shared/hooks";

export function SettingsView() {
  const t = useTranslations("settings");
  const can = useCan();
  const hasFeature = useFeatures();
  return (
    <div className="max-w-4xl space-y-5">
      <PageHeader title={t("title")} />
      <ProfileCard />
      {can.manageMembers ? <WorkspaceCard /> : null}
      <BillingCard />
      <MembersCard />
      {can.manageCampaigns ? <OutcomesCard /> : null}
      {can.manageWorkspace ? <PipelineSettingsCard /> : null}
      {can.manageWorkspace ? <BrandingCard /> : null}
      {hasFeature("EMAIL") ? <EmailSettingsCard /> : null}
      <SecurityCard />
      {can.manageWorkspace ? <AuditLogCard /> : null}
    </div>
  );
}

function ProfileCard() {
  const { data: me } = useMe();
  return me ? <ProfileForm key={me.user.id} /> : null;
}

function ProfileForm() {
  const t = useTranslations("settings");
  const ta = useTranslations("auth");
  const tc = useTranslations("common");
  const { data: me } = useMe();
  const queryClient = useQueryClient();
  const [fullName, setFullName] = useState(me?.user.fullName ?? "");
  const save = useMutation({
    mutationFn: () => api("/me", { method: "PATCH", workspace: false, body: { fullName, locale: me?.user.locale ?? "hu" } }),
    onSuccess: () => { queryClient.invalidateQueries({ queryKey: ["me"] }); toast.success(tc("saved")); },
  });
  return (
    <Card>
      <CardHeader><CardTitle>{t("profile")}</CardTitle></CardHeader>
      <CardContent>
        <form className="flex flex-wrap items-end gap-3" onSubmit={(e) => { e.preventDefault(); save.mutate(); }}>
          <div className="min-w-60 flex-1">
            <Field label={ta("fullName")} htmlFor="profile-name">
              <Input id="profile-name" value={fullName} onChange={(e) => setFullName(e.target.value)} required />
            </Field>
          </div>
          <p className="pb-2 text-sm text-muted-foreground">{me?.user.email}</p>
          <Button type="submit" disabled={save.isPending}>{tc("save")}</Button>
        </form>
      </CardContent>
    </Card>
  );
}

function WorkspaceCard() {
  const ws = useCurrentWorkspace();
  return ws ? <WorkspaceForm key={ws.id} ws={ws} /> : null;
}

function WorkspaceForm({ ws }: { ws: NonNullable<ReturnType<typeof useCurrentWorkspace>> }) {
  const t = useTranslations("settings");
  const tc = useTranslations("common");
  const queryClient = useQueryClient();
  const [form, setForm] = useState({ name: ws.name, defaultRegion: ws.defaultRegion, currency: ws.currency, timezone: ws.timezone });
  const save = useMutation({
    mutationFn: () => api("/workspace", { method: "PATCH", body: form }),
    onSuccess: () => { queryClient.invalidateQueries({ queryKey: ["me"] }); toast.success(tc("saved")); },
    onError: (e) => toast.error((e as Error).message),
  });
  const set = (k: keyof typeof form) => (e: React.ChangeEvent<HTMLInputElement>) => setForm({ ...form, [k]: e.target.value });
  return (
    <Card>
      <CardHeader><CardTitle>{t("workspace")}</CardTitle></CardHeader>
      <CardContent>
        <form className="grid gap-3 sm:grid-cols-2" onSubmit={(e) => { e.preventDefault(); save.mutate(); }}>
          <Field label={t("workspace")} htmlFor="ws-name"><Input id="ws-name" value={form.name} onChange={set("name")} required /></Field>
          <Field label={t("region")} htmlFor="ws-region"><Input id="ws-region" value={form.defaultRegion} onChange={set("defaultRegion")} maxLength={2} required /></Field>
          <Field label={t("currency")} htmlFor="ws-currency"><Input id="ws-currency" value={form.currency} onChange={set("currency")} maxLength={3} required /></Field>
          <Field label={t("timezone")} htmlFor="ws-tz"><Input id="ws-tz" value={form.timezone} onChange={set("timezone")} required /></Field>
          <div className="flex justify-end sm:col-span-2"><Button type="submit" disabled={save.isPending}>{tc("save")}</Button></div>
        </form>
      </CardContent>
    </Card>
  );
}

function MembersCard() {
  const t = useTranslations("settings");
  const tr = useTranslations("roles");
  const can = useCan();
  const { data: me } = useMe();
  const { data: members = [] } = useMembers();
  const queryClient = useQueryClient();
  const [email, setEmail] = useState("");
  const [role, setRole] = useState<WorkspaceRole>("SALES_REP");
  const invalidate = () => queryClient.invalidateQueries({ queryKey: ["members"] });
  const onError = (e: unknown) => toast.error((e as Error).message);

  const add = useMutation({
    mutationFn: () => api<MemberSummary>("/workspace/members", { method: "POST", body: { email, role } }),
    onSuccess: () => { setEmail(""); invalidate(); }, onError,
  });
  const update = useMutation({
    mutationFn: (v: { userId: string; role?: WorkspaceRole; dailyCallGoal?: number }) =>
      api(`/workspace/members/${v.userId}`, { method: "PATCH", body: { role: v.role, dailyCallGoal: v.dailyCallGoal } }),
    onSuccess: invalidate, onError,
  });
  const remove = useMutation({
    mutationFn: (userId: string) => api(`/workspace/members/${userId}`, { method: "DELETE" }),
    onSuccess: invalidate, onError,
  });

  return (
    <Card>
      <CardHeader><CardTitle>{t("members")}</CardTitle></CardHeader>
      <CardContent className="overflow-x-auto p-0">
        <table className="w-full text-sm">
          <thead className="text-left text-xs text-muted-foreground">
            <tr className="border-b">
              <th className="px-4 py-2 font-medium">{t("profile")}</th>
              <th className="px-4 py-2 font-medium">{t("role")}</th>
              <th className="px-4 py-2 font-medium">{t("dailyGoal")}</th>
              <th />
            </tr>
          </thead>
          <tbody>
            {members.map((m) => (
              <tr key={m.userId} className="border-b last:border-0">
                <td className="px-4 py-2"><p className="font-medium">{m.fullName}</p><p className="text-xs text-muted-foreground">{m.email}</p></td>
                <td className="px-4 py-2">
                  {can.manageMembers ? (
                    <Select className="h-8 w-auto" aria-label={t("role")} value={m.role}
                            onChange={(e) => update.mutate({ userId: m.userId, role: e.target.value as WorkspaceRole, dailyCallGoal: m.dailyCallGoal ?? undefined })}>
                      {ROLES.map((r) => <option key={r} value={r}>{tr(r)}</option>)}
                    </Select>
                  ) : tr(m.role)}
                </td>
                <td className="px-4 py-2">
                  {can.manageMembers ? (
                    <Input className="h-8 w-24" type="number" min={0} aria-label={t("dailyGoal")} defaultValue={m.dailyCallGoal ?? ""}
                           onBlur={(e) => {
                             const v = e.target.value === "" ? undefined : Number(e.target.value);
                             if (v !== (m.dailyCallGoal ?? undefined)) update.mutate({ userId: m.userId, dailyCallGoal: v });
                           }} />
                  ) : m.dailyCallGoal ?? "—"}
                </td>
                <td className="px-4 py-2 text-right">
                  {can.manageMembers && m.userId !== me?.user.id ? (
                    <Button variant="ghost" size="icon" aria-label={t("remove")} onClick={() => remove.mutate(m.userId)}><Trash2 /></Button>
                  ) : null}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
        {can.manageMembers ? (
          <form className="flex flex-wrap items-end gap-2 border-t p-4" onSubmit={(e) => { e.preventDefault(); add.mutate(); }}>
            <div className="min-w-60 flex-1">
              <Field label={t("memberEmail")} htmlFor="member-email">
                <Input id="member-email" type="email" value={email} onChange={(e) => setEmail(e.target.value)} required />
              </Field>
            </div>
            <Select className="w-auto" aria-label={t("role")} value={role} onChange={(e) => setRole(e.target.value as WorkspaceRole)}>
              {ROLES.map((r) => <option key={r} value={r}>{tr(r)}</option>)}
            </Select>
            <Button type="submit" disabled={add.isPending}>{t("addMember")}</Button>
          </form>
        ) : null}
      </CardContent>
    </Card>
  );
}

function OutcomesCard() {
  const t = useTranslations("settings");
  const { data: outcomes = [] } = useOutcomes();
  const queryClient = useQueryClient();
  const update = useMutation({
    mutationFn: (o: OutcomeView) => api(`/call-outcomes/${o.id}`, {
      method: "PUT",
      body: {
        labelHu: o.labelHu, labelEn: o.labelEn, reachedContact: o.reachedContact, positive: o.positive,
        finalOutcome: o.finalOutcome, requiresCallback: o.requiresCallback, suppress: o.suppress,
        invalidNumber: o.invalidNumber, leadStatus: o.leadStatus, hotkey: o.hotkey, sortOrder: o.sortOrder, active: o.active,
      },
    }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ["outcomes"] }),
    onError: (e) => toast.error((e as Error).message),
  });
  const flags = [
    ["reachedContact", t("reached")], ["positive", t("positive")], ["finalOutcome", t("final")],
    ["requiresCallback", t("callback")], ["suppress", t("suppress")], ["active", t("active")],
  ] as const;

  return (
    <Card>
      <CardHeader><CardTitle>{t("outcomes")}</CardTitle></CardHeader>
      <CardContent className="overflow-x-auto p-0">
        <table className="w-full text-sm">
          <thead className="text-left text-xs text-muted-foreground">
            <tr className="border-b">
              <th className="px-3 py-2 font-medium">{t("outcomeLabel")} (HU)</th>
              <th className="px-3 py-2 font-medium">{t("outcomeLabel")} (EN)</th>
              <th className="px-3 py-2 font-medium">{t("hotkey")}</th>
              {flags.map(([, label]) => <th key={label} className="px-2 py-2 text-center font-medium">{label}</th>)}
            </tr>
          </thead>
          <tbody>
            {outcomes.map((o) => (
              <tr key={o.id} className="border-b last:border-0">
                <td className="px-3 py-1.5">
                  <Input className="h-8" defaultValue={o.labelHu} aria-label={`${o.code} HU`}
                         onBlur={(e) => e.target.value && e.target.value !== o.labelHu && update.mutate({ ...o, labelHu: e.target.value })} />
                </td>
                <td className="px-3 py-1.5">
                  <Input className="h-8" defaultValue={o.labelEn} aria-label={`${o.code} EN`}
                         onBlur={(e) => e.target.value && e.target.value !== o.labelEn && update.mutate({ ...o, labelEn: e.target.value })} />
                </td>
                <td className="px-3 py-1.5">
                  <Input className="h-8 w-12 text-center" maxLength={1} defaultValue={o.hotkey ?? ""} aria-label={`${o.code} ${t("hotkey")}`}
                         onBlur={(e) => e.target.value !== (o.hotkey ?? "") && update.mutate({ ...o, hotkey: e.target.value.toLowerCase() || undefined })} />
                </td>
                {flags.map(([key, label]) => (
                  <td key={key} className="px-2 py-1.5 text-center">
                    <input type="checkbox" aria-label={`${o.code} ${label}`} checked={o[key]}
                           onChange={(e) => update.mutate({ ...o, [key]: e.target.checked })} />
                  </td>
                ))}
              </tr>
            ))}
          </tbody>
        </table>
      </CardContent>
    </Card>
  );
}
