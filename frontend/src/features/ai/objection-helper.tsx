"use client";

import { useMutation } from "@tanstack/react-query";
import { Sparkles } from "lucide-react";
import { useTranslations } from "next-intl";
import { useState } from "react";
import { toast } from "sonner";
import { api } from "@/api/client";
import type { AiObjectionHelp } from "@/api/types";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { useAiAvailable, useAiLanguage } from "./use-ai";

/** Live help on the calling screen: type what the prospect said, get short answers to say out loud. */
export function ObjectionHelper({ leadId, campaignId }: { leadId: string; campaignId?: string | null }) {
  const available = useAiAvailable();
  if (!available) return null;
  return <ObjectionHelperInner key={leadId} leadId={leadId} campaignId={campaignId} />;
}

function ObjectionHelperInner({ leadId, campaignId }: { leadId: string; campaignId?: string | null }) {
  const t = useTranslations("ai");
  const language = useAiLanguage();
  const [objection, setObjection] = useState("");
  const help = useMutation({
    mutationFn: () => api<AiObjectionHelp>("/ai/objection", {
      method: "POST", body: { language, objection, leadId, campaignId: campaignId ?? undefined },
    }),
    onError: (e) => toast.error((e as Error).message),
  });
  return (
    <Card data-testid="ai-objection">
      <CardHeader><CardTitle className="flex items-center gap-2"><Sparkles className="size-4 text-primary" /> {t("objectionHelper")}</CardTitle></CardHeader>
      <CardContent className="space-y-2">
        <form className="flex gap-2" onSubmit={(e) => { e.preventDefault(); if (objection.trim()) help.mutate(); }}>
          <Input aria-label={t("objectionInput")} placeholder={t("objectionPlaceholder")} maxLength={500} value={objection}
            onChange={(e) => setObjection(e.target.value)} />
          <Button size="sm" type="submit" disabled={help.isPending || !objection.trim()}>{help.isPending ? t("working") : t("suggest")}</Button>
        </form>
        {help.data && !help.isPending ? (
          <div className="space-y-1 text-sm" data-testid="ai-objection-result">
            <ul className="list-disc space-y-1 pl-5">{help.data.responses.map((r, i) => <li key={i}>{r}</li>)}</ul>
            <p><span className="font-medium">{t("followUp")}:</span> {help.data.followUpQuestion}</p>
          </div>
        ) : null}
      </CardContent>
    </Card>
  );
}
