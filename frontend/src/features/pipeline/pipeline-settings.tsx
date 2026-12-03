"use client";

import { useMutation, useQueryClient } from "@tanstack/react-query";
import { ArrowDown, ArrowUp, Plus, Trash2 } from "lucide-react";
import { useTranslations } from "next-intl";
import { useState } from "react";
import { toast } from "sonner";
import { api } from "@/api/client";
import type { PipelineView, StageKind } from "@/api/types";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Field, Input, Select } from "@/components/ui/input";
import { usePipelines } from "@/features/shared/hooks";

interface DraftStage { key: string; id?: string; name: string; kind: StageKind; probability: number }

const KINDS: StageKind[] = ["OPEN", "WON", "LOST"];

export function PipelineSettingsCard() {
  const { data: pipelines = [] } = usePipelines();
  const pipeline = pipelines.find((p) => p.isDefault) ?? pipelines[0];
  // Remount the editor when the saved pipeline changes so the draft starts from the server state.
  return pipeline ? <Editor key={`${pipeline.id}-${pipeline.stages.map((s) => s.id).join()}`} pipeline={pipeline} /> : null;
}

function Editor({ pipeline }: { pipeline: PipelineView }) {
  const t = useTranslations("pipeline");
  const tc = useTranslations("common");
  const queryClient = useQueryClient();
  const [name, setName] = useState(pipeline.name);
  const [stages, setStages] = useState<DraftStage[]>(
    pipeline.stages.map((s) => ({ key: s.id, id: s.id, name: s.name, kind: s.kind, probability: s.probability })));

  const save = useMutation({
    mutationFn: () => api<PipelineView>(`/pipelines/${pipeline.id}`, {
      method: "PUT",
      body: { name, stages: stages.map(({ id, name: n, kind, probability }) => ({ id, name: n, kind, probability })) },
    }),
    onSuccess: () => { queryClient.invalidateQueries({ queryKey: ["pipelines"] }); toast.success(tc("saved")); },
    onError: (e) => toast.error((e as Error).message),
  });

  const update = (i: number, patch: Partial<DraftStage>) =>
    setStages((list) => list.map((s, j) => (j === i ? { ...s, ...patch } : s)));
  const swap = (i: number, j: number) => setStages((list) => {
    if (j < 0 || j >= list.length) return list;
    const next = [...list];
    [next[i], next[j]] = [next[j]!, next[i]!];
    return next;
  });

  return (
    <Card>
      <CardHeader><CardTitle>{t("stages")}</CardTitle></CardHeader>
      <CardContent>
        <form className="space-y-3" onSubmit={(e) => { e.preventDefault(); save.mutate(); }}>
          <Field label={t("pipelineName")} htmlFor="pipeline-name">
            <Input id="pipeline-name" value={name} onChange={(e) => setName(e.target.value)} required maxLength={100} />
          </Field>
          <ol className="space-y-2">
            {stages.map((s, i) => (
              <li key={s.key} className="flex flex-wrap items-center gap-2">
                <span className="w-5 text-right text-xs text-muted-foreground">{i + 1}.</span>
                <Input className="h-8 min-w-40 flex-1" aria-label={t("stageName")} value={s.name} required maxLength={60}
                       onChange={(e) => update(i, { name: e.target.value })} />
                <Select className="h-8 w-auto" aria-label={`${s.name}: ${t("stage")}`} value={s.kind}
                        onChange={(e) => update(i, { kind: e.target.value as StageKind })}>
                  {KINDS.map((k) => <option key={k} value={k}>{t(`kind.${k}`)}</option>)}
                </Select>
                <Input className="h-8 w-20" type="number" min={0} max={100} aria-label={`${s.name}: ${t("probability")}`}
                       value={s.probability} onChange={(e) => update(i, { probability: Number(e.target.value) })} />
                <Button type="button" variant="ghost" size="icon" aria-label={`${s.name} ↑`} onClick={() => swap(i, i - 1)}><ArrowUp /></Button>
                <Button type="button" variant="ghost" size="icon" aria-label={`${s.name} ↓`} onClick={() => swap(i, i + 1)}><ArrowDown /></Button>
                <Button type="button" variant="ghost" size="icon" aria-label={`${s.name}: ${tc("delete")}`}
                        onClick={() => setStages((list) => list.filter((_, j) => j !== i))}><Trash2 /></Button>
              </li>
            ))}
          </ol>
          <div className="flex justify-between gap-2">
            <Button type="button" variant="outline" onClick={() => setStages((list) => [...list,
              { key: crypto.randomUUID(), name: "", kind: "OPEN", probability: 50 }])}>
              <Plus /> {t("addStage")}
            </Button>
            <Button type="submit" disabled={save.isPending}>{tc("save")}</Button>
          </div>
        </form>
      </CardContent>
    </Card>
  );
}
