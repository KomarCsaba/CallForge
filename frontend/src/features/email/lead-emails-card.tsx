"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { ArrowDownLeft, ArrowUpRight, Send } from "lucide-react";
import { useLocale, useTranslations } from "next-intl";
import { useState } from "react";
import { toast } from "sonner";
import { api } from "@/api/client";
import type { EmailCompose, EmailMessage, LeadDetails } from "@/api/types";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Dialog, DialogContent } from "@/components/ui/dialog";
import { Field, Input, Select, Textarea } from "@/components/ui/input";
import { Link } from "@/i18n/navigation";
import { formatDateTime, toDateTimeLocal } from "@/lib/utils";
import { useWorkspaceStore } from "@/stores/workspace";
import { useEmailDraftStore } from "./email-draft-store";
import { useEmailStatus, useEmailTemplates } from "./email-settings";

const TONE = { SCHEDULED: "primary", SENDING: "primary", SENT: "success", FAILED: "danger", CANCELLED: "neutral", RECEIVED: "warning" } as const;

/** E-mail history of a lead, and writing a new message or a scheduled follow-up. */
export function LeadEmailsCard({ lead, readOnly }: { lead: LeadDetails; readOnly: boolean }) {
  const t = useTranslations("email");
  const locale = useLocale();
  const ws = useWorkspaceStore((s) => s.workspaceId);
  const queryClient = useQueryClient();
  const [composing, setComposing] = useState(false);
  const [open, setOpen] = useState<EmailMessage | null>(null);
  const pending = useEmailDraftStore((s) => (s.pending?.leadId === lead.id ? s.pending : null));
  const clearPending = useEmailDraftStore((s) => s.clear);
  const messages = useQuery({
    queryKey: ["lead-emails", ws, lead.id], queryFn: () => api<EmailMessage[]>(`/leads/${lead.id}/emails`), enabled: !!ws,
  });
  const cancel = useMutation({
    mutationFn: (id: string) => api(`/emails/${id}/cancel`, { method: "POST" }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ["lead-emails"] }),
    onError: (e) => toast.error((e as Error).message),
  });

  return (
    <Card>
      <CardHeader>
        <CardTitle>{t("forLead")}</CardTitle>
        {!readOnly && !lead.doNotContact ? (
          <Button size="sm" variant="outline" onClick={() => setComposing(true)}><Send /> {t("write")}</Button>
        ) : null}
      </CardHeader>
      <CardContent className="space-y-2">
        {messages.data?.length === 0 ? <p className="text-sm text-muted-foreground">{t("none")}</p> : null}
        <ul className="space-y-2">
          {messages.data?.map((m) => (
            <li key={m.id} className="rounded-md border text-sm" data-testid="lead-email">
              <button type="button" className="flex w-full items-start gap-2 px-3 py-2 text-left hover:bg-muted/50" onClick={() => setOpen(m)}>
                {m.direction === "INBOUND" ? <ArrowDownLeft className="mt-0.5 size-4 shrink-0 text-warning" aria-label={t("inbound")} />
                  : <ArrowUpRight className="mt-0.5 size-4 shrink-0 text-muted-foreground" aria-label={t("outbound")} />}
                <span className="min-w-0 flex-1">
                  <span className="block truncate font-medium">{m.subject}</span>
                  <span className="block text-xs text-muted-foreground">
                    {m.direction === "INBOUND" ? m.fromAddress : m.toAddress} · {formatDateTime(m.sentAt ?? m.scheduledAt ?? m.createdAt, locale)}
                  </span>
                </span>
                <Badge tone={TONE[m.status]}>{t(`status.${m.status}`)}</Badge>
              </button>
              {m.status === "SCHEDULED" && !readOnly ? (
                <div className="flex justify-end border-t px-2 py-1">
                  <Button size="sm" variant="ghost" onClick={() => cancel.mutate(m.id)}>{t("cancelScheduled")}</Button>
                </div>
              ) : null}
            </li>
          ))}
        </ul>
      </CardContent>
      {composing || pending ? (
        <ComposeDialog lead={lead} initial={pending ?? undefined} onClose={() => { setComposing(false); clearPending(); }} />
      ) : null}
      {open ? (
        <Dialog open onOpenChange={(o) => !o && setOpen(null)}>
          <DialogContent title={open.subject} description={`${open.fromAddress ?? open.senderName ?? ""} → ${open.toAddress}`}>
            <p className="whitespace-pre-wrap text-sm">{open.body}</p>
            {open.error ? <p className="mt-3 text-sm text-danger">{open.error}</p> : null}
            {open.cancelReason ? <p className="mt-3 text-sm text-muted-foreground">{t(`cancelReason.${open.cancelReason}`)}</p> : null}
          </DialogContent>
        </Dialog>
      ) : null}
    </Card>
  );
}

function ComposeDialog({ lead, initial, onClose }: {
  lead: LeadDetails; initial?: { subject: string; body: string }; onClose: () => void;
}) {
  const t = useTranslations("email");
  const tc = useTranslations("common");
  const queryClient = useQueryClient();
  const status = useEmailStatus();
  const templates = useEmailTemplates();
  const defaultTo = lead.contacts.find((c) => c.id === lead.primaryContactId)?.email ?? lead.contacts.find((c) => c.email)?.email ?? "";
  const [draft, setDraft] = useState({ to: defaultTo ?? "", subject: initial?.subject ?? "", body: initial?.body ?? "", later: false, sendAt: "", stopOnReply: true });
  const send = useMutation({
    mutationFn: () => api<EmailMessage>(`/leads/${lead.id}/emails`, {
      method: "POST",
      body: {
        to: draft.to || undefined, subject: draft.subject, body: draft.body, stopOnReply: draft.stopOnReply,
        sendAt: draft.later && draft.sendAt ? new Date(draft.sendAt).toISOString() : undefined,
      } satisfies EmailCompose,
    }),
    onSuccess: (m) => {
      void queryClient.invalidateQueries({ queryKey: ["lead-emails"] });
      if (m.status === "FAILED") toast.error(m.error ?? t("status.FAILED"));
      else toast.success(m.status === "SCHEDULED" ? t("scheduledToast") : t("sentToast"));
      onClose();
    },
    onError: (e) => toast.error((e as Error).message),
  });
  const connected = status.data?.account?.status === "CONNECTED";

  return (
    <Dialog open onOpenChange={(o) => !o && onClose()}>
      <DialogContent title={t("writeTo", { company: lead.company.name })} className="max-w-xl">
        {status.data && !connected ? (
          <p className="text-sm">
            {t("connectFirst")} <Link href="/settings#email" className="text-primary underline">{t("openSettings")}</Link>
          </p>
        ) : (
          <form className="space-y-3" onSubmit={(e) => { e.preventDefault(); send.mutate(); }}>
            {templates.data && templates.data.length > 0 ? (
              <Field label={t("template")} htmlFor="mail-template">
                <Select id="mail-template" defaultValue="" onChange={(e) => {
                  const tpl = templates.data?.find((x) => x.id === e.target.value);
                  if (tpl) setDraft({ ...draft, subject: tpl.subject, body: tpl.body });
                }}>
                  <option value="">—</option>
                  {templates.data.map((tpl) => <option key={tpl.id} value={tpl.id}>{tpl.name}</option>)}
                </Select>
              </Field>
            ) : null}
            <Field label={t("to")} htmlFor="mail-to">
              <Input id="mail-to" type="email" required maxLength={320} value={draft.to} onChange={(e) => setDraft({ ...draft, to: e.target.value })} />
            </Field>
            <Field label={t("subject")} htmlFor="mail-subject">
              <Input id="mail-subject" required maxLength={300} value={draft.subject} onChange={(e) => setDraft({ ...draft, subject: e.target.value })} />
            </Field>
            <Field label={t("body")} htmlFor="mail-body" hint={t("variablesHint")}>
              <Textarea id="mail-body" required rows={8} value={draft.body} onChange={(e) => setDraft({ ...draft, body: e.target.value })} />
            </Field>
            <div className="space-y-2 rounded-md border p-3 text-sm">
              <label className="flex items-center gap-2">
                <input type="checkbox" className="size-4 accent-primary" checked={draft.later}
                  onChange={(e) => setDraft({ ...draft, later: e.target.checked, sendAt: draft.sendAt || toDateTimeLocal(new Date(Date.now() + 3 * 86_400_000)) })} />
                {t("scheduleLater")}
              </label>
              {draft.later ? (
                <Input type="datetime-local" aria-label={t("sendAt")} required value={draft.sendAt}
                  onChange={(e) => setDraft({ ...draft, sendAt: e.target.value })} />
              ) : null}
              <label className="flex items-center gap-2">
                <input type="checkbox" className="size-4 accent-primary" checked={draft.stopOnReply}
                  onChange={(e) => setDraft({ ...draft, stopOnReply: e.target.checked })} />
                {t("stopOnReply")}
              </label>
            </div>
            <div className="flex justify-end gap-2">
              <Button type="button" variant="ghost" onClick={onClose}>{tc("cancel")}</Button>
              <Button type="submit" disabled={send.isPending}><Send /> {draft.later ? t("schedule") : t("send")}</Button>
            </div>
          </form>
        )}
      </DialogContent>
    </Dialog>
  );
}
