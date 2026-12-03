"use client";

import { RotateCcw, Undo2 } from "lucide-react";
import { useTranslations } from "next-intl";
import { useState } from "react";
import type { ObjectionView, ScriptContent } from "@/api/types";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { cn } from "@/lib/utils";
import { renderScript, type ScriptVars } from "./variables";

/** Walks the rep through a branching script: read the step, pick the prospect's answer, continue. */
export function ScriptRunner({ content, vars, compact }: { content: ScriptContent; vars: ScriptVars; compact?: boolean }) {
  const t = useTranslations("scripts");
  const [path, setPath] = useState<string[]>([content.startStepId]);
  const currentId = path[path.length - 1]!;
  const step = content.steps.find((s) => s.id === currentId) ?? content.steps[0];
  if (!step) return null;
  const finished = step.responses.length === 0;

  return (
    <div className="space-y-3" aria-live="polite">
      <div className="flex items-center justify-between gap-2">
        <p className="text-xs font-medium uppercase tracking-wide text-muted-foreground">
          {t("stepOf", { current: path.length })} · {step.title}
        </p>
        <div className="flex gap-1">
          <Button type="button" size="icon" variant="ghost" aria-label={t("back")} disabled={path.length < 2}
                  onClick={() => setPath((p) => p.slice(0, -1))}><Undo2 /></Button>
          <Button type="button" size="icon" variant="ghost" aria-label={t("restart")} disabled={path.length < 2}
                  onClick={() => setPath([content.startStepId])}><RotateCcw /></Button>
        </div>
      </div>
      <ScriptText body={step.body} vars={vars} className={compact ? "text-sm" : "text-base"} />
      {finished ? <p className="text-xs text-muted-foreground">{t("end")}</p> : (
        <div className="flex flex-wrap gap-2" role="group" aria-label={t("responses")}>
          {step.responses.map((r, i) => (
            <Button key={`${r.label}-${i}`} type="button" size="sm" variant={r.nextStepId ? "outline" : "secondary"}
                    onClick={() => r.nextStepId && setPath((p) => [...p, r.nextStepId!])} disabled={!r.nextStepId}>
              {r.label}
            </Button>
          ))}
        </div>
      )}
    </div>
  );
}

export function ScriptText({ body, vars, className }: { body: string; vars: ScriptVars; className?: string }) {
  return (
    <p className={cn("whitespace-pre-line leading-relaxed", className)}>
      {renderScript(body, vars).map((seg, i) =>
        seg.variable ? (
          <mark key={i} className={cn("rounded px-0.5", seg.missing ? "bg-warning/25 text-foreground" : "bg-primary/10 font-medium text-foreground")}>
            {seg.text}
          </mark>
        ) : <span key={i}>{seg.text}</span>)}
    </p>
  );
}

export function ObjectionList({ objections }: { objections: ObjectionView[] }) {
  const t = useTranslations("scripts");
  const [q, setQ] = useState("");
  const needle = q.trim().toLowerCase();
  const visible = needle
    ? objections.filter((o) => `${o.objection} ${o.response} ${o.category ?? ""}`.toLowerCase().includes(needle))
    : objections;
  return (
    <div className="space-y-2">
      <Input placeholder={t("searchObjections")} aria-label={t("searchObjections")} value={q} onChange={(e) => setQ(e.target.value)} className="h-8" />
      {visible.length === 0 ? <p className="text-sm text-muted-foreground">{t("noObjections")}</p> : null}
      {visible.map((o) => (
        <details key={o.id} className="rounded-md border px-3 py-2 text-sm">
          <summary className="cursor-pointer font-medium">
            {o.objection}{o.category ? <span className="ml-1 text-xs font-normal text-muted-foreground">· {o.category}</span> : null}
          </summary>
          <p className="mt-1.5 whitespace-pre-line text-muted-foreground">{o.response}</p>
        </details>
      ))}
    </div>
  );
}
