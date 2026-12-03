"use client";

import { useMutation, useQueryClient } from "@tanstack/react-query";
import { Sparkles } from "lucide-react";
import { useTranslations } from "next-intl";
import { useState } from "react";
import { toast } from "sonner";
import { api } from "@/api/client";
import type { AiScriptDraft, AiScriptRequest, SaveScript, ScriptDetails } from "@/api/types";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent } from "@/components/ui/dialog";
import { Field, Input, Select } from "@/components/ui/input";
import { useCampaigns } from "@/features/shared/hooks";
import { useRouter } from "@/i18n/navigation";
import { useAiAvailable, useAiLanguage } from "./use-ai";

const MAX_BODY = 5000;

/** Turns a draft into a linear script: opening → discovery → pitch → close. */
export function draftToScript(draft: AiScriptDraft, labels: { opening: string; discovery: string; pitch: string; close: string; next: string }): SaveScript {
  const step = (id: string, title: string, body: string, next?: string) => ({
    id, title, body: body.slice(0, MAX_BODY), responses: next ? [{ label: labels.next, nextStepId: next }] : [],
  });
  return {
    name: draft.title.slice(0, 120) || labels.opening,
    content: {
      startStepId: "opening",
      steps: [
        step("opening", labels.opening, draft.opening, "discovery"),
        step("discovery", labels.discovery, draft.discoveryQuestions.map((q) => `• ${q}`).join("\n"), "pitch"),
        step("pitch", labels.pitch, draft.pitch, "close"),
        step("close", labels.close, draft.close),
      ],
    },
  };
}

export function ScriptGeneratorButton() {
  const t = useTranslations("ai");
  const available = useAiAvailable();
  const [open, setOpen] = useState(false);
  if (!available) return null;
  return (
    <>
      <Button variant="outline" onClick={() => setOpen(true)}><Sparkles /> {t("scriptGenerator")}</Button>
      {open ? <ScriptGeneratorDialog onClose={() => setOpen(false)} /> : null}
    </>
  );
}

function ScriptGeneratorDialog({ onClose }: { onClose: () => void }) {
  const t = useTranslations("ai");
  const tc = useTranslations("common");
  const language = useAiLanguage();
  const router = useRouter();
  const queryClient = useQueryClient();
  const { data: campaigns = [] } = useCampaigns();
  const [form, setForm] = useState({ offer: "", audience: "", goal: "", campaignId: "" });
  const [draft, setDraft] = useState<AiScriptDraft | null>(null);
  const [saveObjections, setSaveObjections] = useState(true);

  const generate = useMutation({
    mutationFn: () => api<AiScriptDraft>("/ai/script", {
      method: "POST",
      body: {
        language, offer: form.offer, audience: form.audience || undefined, goal: form.goal || undefined,
        campaignId: form.campaignId || undefined,
      } satisfies AiScriptRequest,
    }),
    onSuccess: setDraft,
    onError: (e) => toast.error((e as Error).message),
  });
  const create = useMutation({
    mutationFn: async (d: AiScriptDraft) => {
      const script = await api<ScriptDetails>("/scripts", {
        method: "POST",
        body: draftToScript(d, {
          opening: t("steps.opening"), discovery: t("steps.discovery"), pitch: t("steps.pitch"), close: t("steps.close"), next: t("steps.next"),
        }),
      });
      if (saveObjections) {
        for (const o of d.objections) {
          await api("/objections", { method: "POST", body: { objection: o.objection.slice(0, 300), response: o.response.slice(0, 2000) } });
        }
      }
      return script;
    },
    onSuccess: (s) => {
      queryClient.invalidateQueries({ queryKey: ["scripts"] });
      queryClient.invalidateQueries({ queryKey: ["objections"] });
      router.push(`/scripts/${s.script.id}`);
    },
    onError: (e) => toast.error((e as Error).message),
  });

  return (
    <Dialog open onOpenChange={(o) => !o && onClose()}>
      <DialogContent title={t("scriptGenerator")} description={t("scriptGeneratorHint")} className="max-w-2xl">
        {!draft ? (
          <form className="space-y-3" onSubmit={(e) => { e.preventDefault(); generate.mutate(); }}>
            <Field label={t("offer")} htmlFor="ai-offer">
              <Input id="ai-offer" required maxLength={300} value={form.offer} onChange={(e) => setForm({ ...form, offer: e.target.value })} />
            </Field>
            <Field label={t("audience")} htmlFor="ai-audience">
              <Input id="ai-audience" maxLength={300} value={form.audience} onChange={(e) => setForm({ ...form, audience: e.target.value })} />
            </Field>
            <Field label={t("callGoal")} htmlFor="ai-goal">
              <Input id="ai-goal" maxLength={300} value={form.goal} onChange={(e) => setForm({ ...form, goal: e.target.value })} />
            </Field>
            <Field label={t("campaign")} htmlFor="ai-campaign">
              <Select id="ai-campaign" value={form.campaignId} onChange={(e) => setForm({ ...form, campaignId: e.target.value })}>
                <option value="">{t("noCampaign")}</option>
                {campaigns.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
              </Select>
            </Field>
            <div className="flex justify-end gap-2">
              <Button type="button" variant="ghost" onClick={onClose}>{tc("cancel")}</Button>
              <Button type="submit" disabled={generate.isPending}><Sparkles /> {generate.isPending ? t("working") : t("generate")}</Button>
            </div>
          </form>
        ) : (
          <div className="space-y-3 text-sm" data-testid="ai-script-draft">
            <p className="text-base font-semibold">{draft.title}</p>
            <DraftPart title={t("steps.opening")}>{draft.opening}</DraftPart>
            <DraftPart title={t("steps.discovery")}>
              <ul className="list-disc pl-5">{draft.discoveryQuestions.map((q, i) => <li key={i}>{q}</li>)}</ul>
            </DraftPart>
            <DraftPart title={t("steps.pitch")}>{draft.pitch}</DraftPart>
            <DraftPart title={t("objections")}>
              <ul className="space-y-1">{draft.objections.map((o, i) => <li key={i}><span className="font-medium">{o.objection}</span> – {o.response}</li>)}</ul>
            </DraftPart>
            <DraftPart title={t("steps.close")}>{draft.close}</DraftPart>
            <label className="flex items-center gap-2">
              <input type="checkbox" checked={saveObjections} onChange={(e) => setSaveObjections(e.target.checked)} /> {t("saveObjections")}
            </label>
            <p className="text-xs text-muted-foreground">{t("disclaimer")}</p>
            <div className="flex justify-end gap-2">
              <Button variant="ghost" onClick={() => setDraft(null)}>{t("back")}</Button>
              <Button onClick={() => create.mutate(draft)} disabled={create.isPending}>{t("createScript")}</Button>
            </div>
          </div>
        )}
      </DialogContent>
    </Dialog>
  );
}

function DraftPart({ title, children }: { title: string; children: React.ReactNode }) {
  return (
    <div>
      <p className="text-xs font-medium uppercase tracking-wide text-muted-foreground">{title}</p>
      <div className="whitespace-pre-wrap">{children}</div>
    </div>
  );
}
