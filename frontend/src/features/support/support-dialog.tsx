"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { LifeBuoy } from "lucide-react";
import { useLocale, useTranslations } from "next-intl";
import { useState } from "react";
import { toast } from "sonner";
import { api } from "@/api/client";
import { TICKET_CATEGORIES, type NewSupportTicket, type SupportTicketPage, type TicketCategory } from "@/api/types";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogTrigger } from "@/components/ui/dialog";
import { Field, Input, Select, Textarea } from "@/components/ui/input";
import { formatDateTime } from "@/lib/utils";
import { useWorkspaceStore } from "@/stores/workspace";

/** "Report a problem": bug reports, questions, feedback and abuse reports to the platform operators. */
export function SupportDialog({ triggerClassName, label }: { triggerClassName?: string; label?: boolean }) {
  const t = useTranslations("support");
  const [open, setOpen] = useState(false);
  return (
    <Dialog open={open} onOpenChange={setOpen}>
      <DialogTrigger asChild>
        <Button variant="ghost" size={label ? "sm" : "icon"} aria-label={t("open")} title={t("open")} className={triggerClassName}>
          <LifeBuoy />{label ? t("open") : null}
        </Button>
      </DialogTrigger>
      {open ? <SupportContent onDone={() => setOpen(false)} /> : null}
    </Dialog>
  );
}

function SupportContent({ onDone }: { onDone: () => void }) {
  const t = useTranslations("support");
  const tc = useTranslations("common");
  const locale = useLocale();
  const workspaceId = useWorkspaceStore((s) => s.workspaceId);
  const queryClient = useQueryClient();
  const [draft, setDraft] = useState<{ category: TicketCategory; subject: string; body: string }>({ category: "BUG", subject: "", body: "" });
  const mine = useQuery({
    queryKey: ["support-tickets"],
    queryFn: () => api<SupportTicketPage>("/support/tickets?size=5", { workspace: false }),
  });
  const submit = useMutation({
    mutationFn: () => api("/support/tickets", {
      method: "POST", workspace: false,
      body: { ...draft, workspaceId: workspaceId ?? undefined, pageUrl: window.location.pathname } satisfies NewSupportTicket,
    }),
    onSuccess: () => {
      toast.success(t("sent"));
      void queryClient.invalidateQueries({ queryKey: ["support-tickets"] });
      onDone();
    },
    onError: (e) => toast.error((e as Error).message),
  });

  return (
    <DialogContent title={t("title")} description={t("description")}>
      <form className="space-y-3" onSubmit={(e) => { e.preventDefault(); submit.mutate(); }}>
        <Field label={t("category")} htmlFor="ticket-category">
          <Select id="ticket-category" value={draft.category}
            onChange={(e) => setDraft({ ...draft, category: e.target.value as TicketCategory })}>
            {TICKET_CATEGORIES.map((c) => <option key={c} value={c}>{t(`categories.${c}`)}</option>)}
          </Select>
        </Field>
        <Field label={t("subject")} htmlFor="ticket-subject">
          <Input id="ticket-subject" required maxLength={200} value={draft.subject}
            onChange={(e) => setDraft({ ...draft, subject: e.target.value })} />
        </Field>
        <Field label={t("body")} htmlFor="ticket-body" hint={draft.category === "ABUSE" ? t("abuseHint") : undefined}>
          <Textarea id="ticket-body" required maxLength={5000} rows={5} value={draft.body}
            onChange={(e) => setDraft({ ...draft, body: e.target.value })} />
        </Field>
        <div className="flex justify-end gap-2">
          <Button type="button" variant="ghost" onClick={onDone}>{tc("cancel")}</Button>
          <Button type="submit" disabled={submit.isPending}>{t("send")}</Button>
        </div>
      </form>
      {mine.data && mine.data.total > 0 ? (
        <div className="mt-5 space-y-2 border-t pt-4">
          <p className="text-sm font-medium">{t("previous")}</p>
          <ul className="space-y-2">
            {mine.data.items.map((ticket) => (
              <li key={ticket.id} className="rounded-md border p-2 text-sm">
                <div className="flex items-center justify-between gap-2">
                  <span className="truncate font-medium">{ticket.subject}</span>
                  <Badge tone={ticket.status === "RESOLVED" ? "success" : ticket.status === "IN_PROGRESS" ? "primary" : "neutral"}>
                    {t(`statuses.${ticket.status}`)}
                  </Badge>
                </div>
                <p className="text-xs text-muted-foreground">{formatDateTime(ticket.createdAt, locale)}</p>
                {ticket.operatorNote ? <p className="mt-1 text-muted-foreground">{t("reply")}: {ticket.operatorNote}</p> : null}
              </li>
            ))}
          </ul>
        </div>
      ) : null}
    </DialogContent>
  );
}
