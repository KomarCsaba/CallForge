"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Mail, Plus, Trash2 } from "lucide-react";
import { useTranslations } from "next-intl";
import { useEffect, useState } from "react";
import { toast } from "sonner";
import { api } from "@/api/client";
import type { EmailStatus, EmailTemplate, MailProviderType, SaveEmailTemplate } from "@/api/types";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Field, Input, Textarea } from "@/components/ui/input";
import { useCan } from "@/features/shared/hooks";
import { useWorkspaceStore } from "@/stores/workspace";

const PROVIDERS: MailProviderType[] = ["GMAIL", "OUTLOOK", "DEV"];

export function useEmailStatus() {
  const ws = useWorkspaceStore((s) => s.workspaceId);
  return useQuery({ queryKey: ["email-status", ws], queryFn: () => api<EmailStatus>("/email/status"), enabled: !!ws });
}

export function useEmailTemplates() {
  const ws = useWorkspaceStore((s) => s.workspaceId);
  return useQuery({ queryKey: ["email-templates", ws], queryFn: () => api<EmailTemplate[]>("/email/templates"), enabled: !!ws });
}

/** Connects the user's own mailbox (OAuth) and manages the workspace's e-mail templates. */
export function EmailSettingsCard() {
  const t = useTranslations("email");
  const queryClient = useQueryClient();
  const status = useEmailStatus();
  const connect = useMutation({
    mutationFn: (provider: MailProviderType) => api<{ url: string }>(`/email/connect/${provider}`, { method: "POST" }),
    onSuccess: ({ url }) => { window.location.href = url; },
    onError: (e) => toast.error((e as Error).message),
  });
  const disconnect = useMutation({
    mutationFn: () => api("/email/account", { method: "DELETE" }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ["email-status"] }),
    onError: (e) => toast.error((e as Error).message),
  });
  // Result of the OAuth round trip, reported by the backend redirect (?email=connected|denied|failed|expired).
  useEffect(() => {
    const result = new URLSearchParams(window.location.search).get("email");
    if (!result) return;
    if (result === "connected") toast.success(t("connected"));
    else toast.error(t(`connectResult.${result === "denied" || result === "expired" ? result : "failed"}`));
    window.history.replaceState(null, "", window.location.pathname);
  }, [t]);

  const account = status.data?.account;
  const available = PROVIDERS.filter((p) => status.data?.providers[p]);
  return (
    <Card id="email">
      <CardHeader><CardTitle>{t("title")}</CardTitle></CardHeader>
      <CardContent className="space-y-4">
        <p className="text-sm text-muted-foreground">{t("intro")}</p>
        {account ? (
          <div className="flex flex-wrap items-center justify-between gap-2 rounded-md border p-3">
            <div className="flex items-center gap-2 text-sm">
              <Mail className="size-4 text-muted-foreground" aria-hidden />
              <span className="font-medium">{account.address}</span>
              <Badge>{t(`providers.${account.provider}`)}</Badge>
              {account.status === "ERROR" ? <Badge tone="danger">{t("needsReconnect")}</Badge> : null}
            </div>
            <Button variant="ghost" size="sm" onClick={() => disconnect.mutate()}>{t("disconnect")}</Button>
          </div>
        ) : null}
        {account?.lastError ? <p className="text-sm text-danger">{account.lastError}</p> : null}
        {!account || account.status === "ERROR" ? (
          available.length === 0 ? <p className="text-sm text-muted-foreground">{t("notConfigured")}</p> : (
            <div className="flex flex-wrap gap-2">
              {available.map((p) => (
                <Button key={p} variant="outline" onClick={() => connect.mutate(p)} disabled={connect.isPending}>
                  <Mail /> {t("connectWith", { provider: t(`providers.${p}`) })}
                </Button>
              ))}
            </div>
          )
        ) : null}
        <TemplateManager />
      </CardContent>
    </Card>
  );
}

function TemplateManager() {
  const t = useTranslations("email");
  const tc = useTranslations("common");
  const can = useCan();
  const queryClient = useQueryClient();
  const templates = useEmailTemplates();
  const [draft, setDraft] = useState<(SaveEmailTemplate & { id?: string }) | null>(null);
  const invalidate = () => queryClient.invalidateQueries({ queryKey: ["email-templates"] });
  const save = useMutation({
    mutationFn: (d: SaveEmailTemplate & { id?: string }) => d.id
      ? api(`/email/templates/${d.id}`, { method: "PUT", body: { name: d.name, subject: d.subject, body: d.body } })
      : api("/email/templates", { method: "POST", body: d }),
    onSuccess: () => { setDraft(null); void invalidate(); toast.success(tc("saved")); },
    onError: (e) => toast.error((e as Error).message),
  });
  const remove = useMutation({ mutationFn: (id: string) => api(`/email/templates/${id}`, { method: "DELETE" }), onSuccess: invalidate });

  return (
    <section className="space-y-2 border-t pt-4">
      <div className="flex items-center justify-between gap-2">
        <h3 className="text-sm font-medium">{t("templates")}</h3>
        {can.manageCampaigns && !draft ? (
          <Button size="sm" variant="outline" onClick={() => setDraft({ name: "", subject: "", body: "" })}><Plus /> {t("newTemplate")}</Button>
        ) : null}
      </div>
      {templates.data?.length === 0 && !draft ? <p className="text-sm text-muted-foreground">{t("noTemplates")}</p> : null}
      <ul className="divide-y rounded-md border empty:hidden">
        {templates.data?.map((tpl) => (
          <li key={tpl.id} className="flex items-center justify-between gap-2 px-3 py-2 text-sm">
            <button type="button" className="min-w-0 text-left" disabled={!can.manageCampaigns} onClick={() => setDraft(tpl)}>
              <span className="block font-medium">{tpl.name}</span>
              <span className="block truncate text-xs text-muted-foreground">{tpl.subject}</span>
            </button>
            {can.manageCampaigns ? (
              <Button variant="ghost" size="icon" aria-label={`${tc("delete")}: ${tpl.name}`} onClick={() => remove.mutate(tpl.id)}><Trash2 /></Button>
            ) : null}
          </li>
        ))}
      </ul>
      {draft ? (
        <form className="space-y-2 rounded-md border p-3" onSubmit={(e) => { e.preventDefault(); save.mutate(draft); }}>
          <Field label={t("templateName")} htmlFor="tpl-name">
            <Input id="tpl-name" required maxLength={200} value={draft.name} onChange={(e) => setDraft({ ...draft, name: e.target.value })} />
          </Field>
          <Field label={t("subject")} htmlFor="tpl-subject">
            <Input id="tpl-subject" required maxLength={300} value={draft.subject} onChange={(e) => setDraft({ ...draft, subject: e.target.value })} />
          </Field>
          <Field label={t("body")} htmlFor="tpl-body" hint={t("variablesHint")}>
            <Textarea id="tpl-body" required rows={6} value={draft.body} onChange={(e) => setDraft({ ...draft, body: e.target.value })} />
          </Field>
          <div className="flex justify-end gap-2">
            <Button type="button" variant="ghost" onClick={() => setDraft(null)}>{tc("cancel")}</Button>
            <Button type="submit" disabled={save.isPending}>{tc("save")}</Button>
          </div>
        </form>
      ) : null}
    </section>
  );
}
