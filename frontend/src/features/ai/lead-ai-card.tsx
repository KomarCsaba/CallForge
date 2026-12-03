"use client";

import { useMutation, useQueryClient } from "@tanstack/react-query";
import { Copy, Mail, NotebookPen, Sparkles } from "lucide-react";
import { useTranslations } from "next-intl";
import { useState } from "react";
import { toast } from "sonner";
import { api } from "@/api/client";
import type { AiCompanyBrief, AiEmailDraft, AiLeadScore, AiNoteSummary, LeadDetails } from "@/api/types";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { useEmailDraftStore } from "@/features/email/email-draft-store";
import { useFeatures } from "@/features/shared/hooks";
import { copyText, useAiAvailable, useAiLanguage } from "./use-ai";

type Result =
  | { task: "score"; value: AiLeadScore }
  | { task: "brief"; value: AiCompanyBrief }
  | { task: "summary"; value: AiNoteSummary }
  | { task: "email"; value: AiEmailDraft };

const RATING_TONE = { HOT: "danger", WARM: "warning", COLD: "neutral" } as const;
const SENTIMENT_TONE = { POSITIVE: "success", NEUTRAL: "neutral", NEGATIVE: "danger" } as const;

/** AI suggestions for a lead: score, company brief, note summary and an e-mail draft. Nothing is saved automatically. */
export function LeadAiCard({ lead, readOnly }: { lead: LeadDetails; readOnly: boolean }) {
  const available = useAiAvailable();
  if (!available || readOnly) return null;
  return <LeadAiCardInner lead={lead} />;
}

function LeadAiCardInner({ lead }: { lead: LeadDetails }) {
  const t = useTranslations("ai");
  const language = useAiLanguage();
  const hasFeature = useFeatures();
  const openDraft = useEmailDraftStore((s) => s.open);
  const [result, setResult] = useState<Result | null>(null);
  const [emailGoal, setEmailGoal] = useState<string | null>(null);
  const queryClient = useQueryClient();
  const appendToNotes = useMutation({
    mutationFn: (text: string) => api(`/leads/${lead.id}/notes`, {
      method: "PUT", body: { notes: lead.notes ? `${lead.notes}\n\n${text}` : text },
    }),
    onSuccess: () => { queryClient.invalidateQueries({ queryKey: ["lead", lead.id] }); toast.success(t("addedToNotes")); },
    onError: (e) => toast.error((e as Error).message),
  });

  const run = useMutation({
    mutationFn: async (task: Result["task"]): Promise<Result> => {
      const base = `/leads/${lead.id}/ai`;
      switch (task) {
        case "score": return { task, value: await api<AiLeadScore>(`${base}/score`, { method: "POST", body: { language } }) };
        case "brief": return { task, value: await api<AiCompanyBrief>(`${base}/brief`, { method: "POST", body: { language } }) };
        case "summary": return { task, value: await api<AiNoteSummary>(`${base}/note-summary`, { method: "POST", body: { language } }) };
        case "email": return {
          task, value: await api<AiEmailDraft>(`${base}/email`, { method: "POST", body: { language, goal: emailGoal || undefined } }),
        };
      }
    },
    onSuccess: (r) => { setResult(r); if (r.task === "email") setEmailGoal(null); },
    onError: (e) => toast.error((e as Error).message),
  });

  const copy = (text: string) => copyText(text).then(() => toast.success(t("copied")), () => toast.error(t("copyFailed")));

  return (
    <Card data-testid="ai-card">
      <CardHeader>
        <CardTitle className="flex items-center gap-2"><Sparkles className="size-4 text-primary" /> {t("title")}</CardTitle>
      </CardHeader>
      <CardContent className="space-y-3">
        <div className="flex flex-wrap gap-2">
          <Button size="sm" variant="outline" disabled={run.isPending} onClick={() => run.mutate("score")}>{t("score")}</Button>
          <Button size="sm" variant="outline" disabled={run.isPending} onClick={() => run.mutate("brief")}>{t("brief")}</Button>
          <Button size="sm" variant="outline" disabled={run.isPending} onClick={() => run.mutate("summary")}>{t("summary")}</Button>
          <Button size="sm" variant="outline" disabled={run.isPending} onClick={() => setEmailGoal(emailGoal == null ? "" : null)}>
            <Mail /> {t("email")}
          </Button>
        </div>
        {emailGoal != null ? (
          <form className="flex gap-2" onSubmit={(e) => { e.preventDefault(); run.mutate("email"); }}>
            <Input aria-label={t("emailGoal")} placeholder={t("emailGoalPlaceholder")} maxLength={500} value={emailGoal}
              onChange={(e) => setEmailGoal(e.target.value)} />
            <Button size="sm" type="submit" disabled={run.isPending}>{t("generate")}</Button>
          </form>
        ) : null}
        {run.isPending ? <p className="text-sm text-muted-foreground" role="status">{t("working")}</p> : null}
        {result && !run.isPending ? (
          <div className="space-y-2 rounded-md border bg-muted/30 p-3 text-sm" data-testid="ai-result">
            {result.task === "score" ? (
              <>
                <div className="flex items-center gap-2">
                  <span className="text-2xl font-semibold tabular-nums">{result.value.score}</span>
                  <Badge tone={RATING_TONE[result.value.rating]}>{t(`ratings.${result.value.rating}`)}</Badge>
                </div>
                <List items={result.value.reasons} />
                <p><span className="font-medium">{t("nextStep")}:</span> {result.value.nextStep}</p>
              </>
            ) : result.task === "brief" ? (
              <>
                <p>{result.value.summary}</p>
                <Section title={t("talkingPoints")} items={result.value.talkingPoints} />
                <Section title={t("openQuestions")} items={result.value.openQuestions} />
              </>
            ) : result.task === "summary" ? (
              <>
                <div className="flex items-start justify-between gap-2">
                  <p>{result.value.summary}</p>
                  <Badge tone={SENTIMENT_TONE[result.value.sentiment]}>{t(`sentiments.${result.value.sentiment}`)}</Badge>
                </div>
                <Section title={t("actionItems")} items={result.value.actionItems} />
                <div className="flex flex-wrap gap-2">
                  <Button size="sm" variant="outline" disabled={appendToNotes.isPending}
                    onClick={() => appendToNotes.mutate([`${t("summaryNoteHeading")}: ${result.value.summary}`, ...result.value.actionItems.map((a) => `- ${a}`)].join("\n"))}>
                    <NotebookPen /> {t("addToNotes")}
                  </Button>
                  <Button size="sm" variant="ghost" onClick={() => copy([result.value.summary, ...result.value.actionItems.map((a) => `- ${a}`)].join("\n"))}>
                    <Copy /> {t("copy")}
                  </Button>
                </div>
              </>
            ) : (
              <>
                <p className="font-medium">{result.value.subject}</p>
                <p className="whitespace-pre-wrap">{result.value.body}</p>
                <div className="flex flex-wrap gap-2">
                  {hasFeature("EMAIL") ? (
                    <Button size="sm" onClick={() => openDraft({ leadId: lead.id, subject: result.value.subject, body: result.value.body })}>
                      <Mail /> {t("openInComposer")}
                    </Button>
                  ) : null}
                  <Button size="sm" variant="ghost" onClick={() => copy(`${result.value.subject}\n\n${result.value.body}`)}><Copy /> {t("copy")}</Button>
                </div>
              </>
            )}
          </div>
        ) : null}
        <p className="text-xs text-muted-foreground">{t("disclaimer")}</p>
      </CardContent>
    </Card>
  );
}

function List({ items }: { items: string[] }) {
  return <ul className="list-disc space-y-0.5 pl-5">{items.map((i, n) => <li key={n}>{i}</li>)}</ul>;
}

function Section({ title, items }: { title: string; items: string[] }) {
  if (!items.length) return null;
  return <div><p className="font-medium">{title}</p><List items={items} /></div>;
}
