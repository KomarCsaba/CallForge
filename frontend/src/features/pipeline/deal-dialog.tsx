"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Trash2 } from "lucide-react";
import { useTranslations } from "next-intl";
import { useState } from "react";
import { useForm } from "react-hook-form";
import { toast } from "sonner";
import { api } from "@/api/client";
import type { DealView, LeadPage, PipelineView, SaveDeal } from "@/api/types";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent } from "@/components/ui/dialog";
import { Field, Input, Select, Textarea } from "@/components/ui/input";
import { useCan, useCampaigns, useCurrentWorkspace, useMembers } from "@/features/shared/hooks";

interface FormValues {
  title: string;
  value: string;
  currency: string;
  probability: string;
  expectedCloseDate: string;
  ownerId: string;
  campaignId: string;
  collectedRevenue: string;
  notes: string;
  stageId: string;
}

const num = (s: string) => (s.trim() === "" ? undefined : Number(s));

/** Create (pass `leadId` or let the user search) or edit (pass `deal`) a deal. */
export function DealDialog({ open, onOpenChange, pipeline, deal, leadId, leadName }: {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  pipeline?: PipelineView;
  deal?: DealView;
  leadId?: string;
  leadName?: string;
}) {
  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      {open ? <DealForm key={deal?.id ?? "new"} onDone={() => onOpenChange(false)} pipeline={pipeline} deal={deal}
                        leadId={leadId} leadName={leadName} /> : null}
    </Dialog>
  );
}

function DealForm({ onDone, pipeline, deal, leadId, leadName }: {
  onDone: () => void; pipeline?: PipelineView; deal?: DealView; leadId?: string; leadName?: string;
}) {
  const t = useTranslations("pipeline");
  const tc = useTranslations("common");
  const queryClient = useQueryClient();
  const workspace = useCurrentWorkspace();
  const can = useCan();
  const { data: members = [] } = useMembers();
  const { data: campaigns = [] } = useCampaigns();
  const [lead, setLead] = useState<{ id: string; name: string } | null>(
    deal ? { id: deal.leadId, name: deal.companyName } : leadId ? { id: leadId, name: leadName ?? "" } : null);
  const openStages = pipeline?.stages.filter((s) => s.kind === "OPEN") ?? [];
  const form = useForm<FormValues>({
    defaultValues: {
      title: deal?.title ?? leadName ?? "",
      value: deal?.value?.toString() ?? "",
      currency: deal?.currency ?? workspace?.currency ?? "HUF",
      probability: deal?.probability?.toString() ?? "",
      expectedCloseDate: deal?.expectedCloseDate ?? "",
      ownerId: deal?.ownerId ?? "",
      campaignId: deal?.campaignId ?? "",
      collectedRevenue: deal?.collectedRevenue?.toString() ?? "",
      notes: deal?.notes ?? "",
      stageId: openStages[0]?.id ?? "",
    },
  });
  const stage = pipeline?.stages.find((s) => s.id === (deal?.stageId ?? form.watch("stageId")));

  const save = useMutation({
    mutationFn: (v: FormValues) => {
      const body: SaveDeal = {
        title: v.title.trim(),
        value: num(v.value),
        currency: v.currency.trim() || undefined,
        probability: num(v.probability),
        expectedCloseDate: v.expectedCloseDate || undefined,
        ownerId: v.ownerId || undefined,
        campaignId: v.campaignId || undefined,
        collectedRevenue: num(v.collectedRevenue),
        notes: v.notes || undefined,
      };
      if (deal) return api<DealView>(`/deals/${deal.id}`, { method: "PUT", body });
      if (!lead) throw new Error(t("lead"));
      return api<DealView>("/deals", { method: "POST", body: { leadId: lead.id, stageId: v.stageId || undefined, deal: body } });
    },
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ["deals"] });
      toast.success(tc("saved"));
      onDone();
    },
    onError: (e) => toast.error((e as Error).message),
  });
  const remove = useMutation({
    mutationFn: () => api(`/deals/${deal!.id}`, { method: "DELETE" }),
    onSuccess: () => { queryClient.invalidateQueries({ queryKey: ["deals"] }); onDone(); },
    onError: (e) => toast.error((e as Error).message),
  });

  return (
    <DialogContent title={deal ? t("editDeal") : t("newDeal")} className="max-w-xl">
      <form className="grid gap-3 sm:grid-cols-2" onSubmit={form.handleSubmit((v) => save.mutate(v))}>
        <div className="sm:col-span-2">
          {lead ? (
            <Field label={t("lead")} htmlFor="deal-lead">
              <div className="flex items-center gap-2">
                <Input id="deal-lead" value={lead.name} readOnly />
                {!deal && !leadId ? <Button type="button" variant="outline" onClick={() => setLead(null)}>{tc("edit")}</Button> : null}
              </div>
            </Field>
          ) : (
            <LeadPicker onPick={(l) => { setLead(l); if (!form.getValues("title")) form.setValue("title", l.name); }} />
          )}
        </div>
        <div className="sm:col-span-2">
          <Field label={t("dealTitle")} htmlFor="deal-title">
            <Input id="deal-title" required maxLength={200} {...form.register("title", { required: true })} />
          </Field>
        </div>
        <Field label={t("value")} htmlFor="deal-value">
          <Input id="deal-value" type="number" min={0} step="any" {...form.register("value")} />
        </Field>
        <Field label="ISO" htmlFor="deal-currency">
          <Input id="deal-currency" maxLength={3} {...form.register("currency")} />
        </Field>
        <Field label={t("probability")} htmlFor="deal-probability"
               hint={stage ? t("probabilityHint", { value: stage.probability }) : undefined}>
          <Input id="deal-probability" type="number" min={0} max={100} {...form.register("probability")} />
        </Field>
        <Field label={t("expectedClose")} htmlFor="deal-close">
          <Input id="deal-close" type="date" {...form.register("expectedCloseDate")} />
        </Field>
        {!deal && openStages.length > 0 ? (
          <Field label={t("stage")} htmlFor="deal-stage">
            <Select id="deal-stage" {...form.register("stageId")}>
              {openStages.map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}
            </Select>
          </Field>
        ) : null}
        {can.assignLeads ? (
          <Field label={t("owner")} htmlFor="deal-owner">
            <Select id="deal-owner" {...form.register("ownerId")}>
              <option value="">—</option>
              {members.map((m) => <option key={m.userId} value={m.userId}>{m.fullName}</option>)}
            </Select>
          </Field>
        ) : null}
        <Field label={t("campaign")} htmlFor="deal-campaign">
          <Select id="deal-campaign" {...form.register("campaignId")}>
            <option value="">—</option>
            {campaigns.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
          </Select>
        </Field>
        {deal?.status === "WON" ? (
          <Field label={t("collectedRevenue")} htmlFor="deal-collected">
            <Input id="deal-collected" type="number" min={0} step="any" {...form.register("collectedRevenue")} />
          </Field>
        ) : null}
        <div className="sm:col-span-2">
          <Field label={t("notes")} htmlFor="deal-notes"><Textarea id="deal-notes" rows={3} {...form.register("notes")} /></Field>
        </div>
        <div className="flex items-center justify-between gap-2 sm:col-span-2">
          {deal && can.assignLeads ? (
            <Button type="button" variant="ghost" onClick={() => remove.mutate()} disabled={remove.isPending}>
              <Trash2 /> {t("delete")}
            </Button>
          ) : <span />}
          <div className="flex gap-2">
            <Button type="button" variant="outline" onClick={onDone}>{tc("cancel")}</Button>
            <Button type="submit" disabled={save.isPending || !lead}>{deal ? tc("save") : tc("create")}</Button>
          </div>
        </div>
      </form>
    </DialogContent>
  );
}

function LeadPicker({ onPick }: { onPick: (lead: { id: string; name: string }) => void }) {
  const t = useTranslations("pipeline");
  const [q, setQ] = useState("");
  const results = useQuery({
    queryKey: ["lead-search", q],
    queryFn: () => api<LeadPage>("/leads", { query: { q, size: 8 } }),
    enabled: q.trim().length >= 2,
  });
  return (
    <Field label={t("lead")} htmlFor="deal-lead-search">
      <Input id="deal-lead-search" placeholder={t("searchLead")} value={q} onChange={(e) => setQ(e.target.value)} autoComplete="off" />
      {results.data && results.data.items.length > 0 ? (
        <ul className="mt-1 max-h-48 overflow-y-auto rounded-md border" role="listbox" aria-label={t("lead")}>
          {results.data.items.map((l) => (
            <li key={l.id}>
              <button type="button" role="option" aria-selected={false}
                      className="w-full px-3 py-1.5 text-left text-sm hover:bg-muted"
                      onClick={() => onPick({ id: l.id, name: l.companyName })}>
                {l.companyName}{l.city ? <span className="text-muted-foreground"> · {l.city}</span> : null}
              </button>
            </li>
          ))}
        </ul>
      ) : null}
    </Field>
  );
}
