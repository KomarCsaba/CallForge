"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Archive, ArrowLeft, Plus, Trash2 } from "lucide-react";
import { useLocale, useTranslations } from "next-intl";
import { useRef, useState } from "react";
import { toast } from "sonner";
import { api, ApiError } from "@/api/client";
import type { ScriptContent, ScriptDetails, ScriptStep, ScriptVersionView, VersionStats } from "@/api/types";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Field, Input, Select, Textarea } from "@/components/ui/input";
import { Skeleton } from "@/components/ui/misc";
import { useCan, useMe } from "@/features/shared/hooks";
import { Link } from "@/i18n/navigation";
import { formatDateTime, formatPercent } from "@/lib/utils";
import { useWorkspaceStore } from "@/stores/workspace";
import { ScriptRunner } from "./script-runner";
import { newStepId, SCRIPT_VARIABLES, type ScriptVars } from "./variables";

export function ScriptEditor({ id }: { id: string }) {
  const ws = useWorkspaceStore((s) => s.workspaceId);
  const script = useQuery({ queryKey: ["script", ws, id], queryFn: () => api<ScriptDetails>(`/scripts/${id}`), enabled: !!ws });
  if (!script.data) return <Skeleton className="h-96" />;
  // Remount on every saved version so the draft always starts from the server state.
  return <Editor key={`${script.data.script.currentVersion}`} details={script.data} />;
}

function Editor({ details }: { details: ScriptDetails }) {
  const t = useTranslations("scripts");
  const tc = useTranslations("common");
  const locale = useLocale();
  const can = useCan();
  const { data: me } = useMe();
  const queryClient = useQueryClient();
  const readOnly = !can.manageCampaigns;
  const [name, setName] = useState(details.script.name);
  const [description, setDescription] = useState(details.script.description ?? "");
  const [content, setContent] = useState<ScriptContent>(details.content);
  const [changeNote, setChangeNote] = useState("");
  const [viewing, setViewing] = useState<ScriptVersionView | null>(null);
  const id = details.script.id;

  const sampleVars: ScriptVars = {
    company: "Példa Kft.", contact: locale === "hu" ? "Kovács Anna" : "Anna Smith", rep: me?.user.fullName,
    offer: locale === "hu" ? "weboldal-fejlesztés" : "website development", city: "Budapest", industry: locale === "hu" ? "vendéglátás" : "hospitality",
  };

  const save = useMutation({
    mutationFn: () => api<ScriptDetails>(`/scripts/${id}`, {
      method: "PUT",
      body: { name, description: description || undefined, content, changeNote: changeNote || undefined, version: details.version },
    }),
    onSuccess: (d) => { queryClient.setQueryData(["script", useWorkspaceStore.getState().workspaceId, id], d);
      queryClient.invalidateQueries({ queryKey: ["scripts"] }); toast.success(tc("saved")); },
    onError: (e) => toast.error(e instanceof ApiError && e.status === 409 ? t("conflict") : (e as Error).message),
  });
  const archive = useMutation({
    mutationFn: () => api(`/scripts/${id}/archive`, { method: "POST", body: { archived: !details.script.archived } }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ["script"] }),
  });
  const stats = useQuery({ queryKey: ["script-stats", id], queryFn: () => api<VersionStats[]>(`/scripts/${id}/stats`) });

  const openVersion = async (versionNo: number) => setViewing(await api<ScriptVersionView>(`/scripts/${id}/versions/${versionNo}`));

  const updateStep = (index: number, patch: Partial<ScriptStep>) =>
    setContent((c) => ({ ...c, steps: c.steps.map((s, i) => (i === index ? { ...s, ...patch } : s)) }));
  const addStep = () => setContent((c) => {
    const stepId = newStepId(c.steps.map((s) => s.id));
    return { ...c, steps: [...c.steps, { id: stepId, title: t("newStep"), body: "", responses: [] }] };
  });
  const removeStep = (index: number) => setContent((c) => {
    const removed = c.steps[index]!.id;
    const steps = c.steps.filter((_, i) => i !== index).map((s) => ({
      ...s, responses: s.responses.map((r) => (r.nextStepId === removed ? { ...r, nextStepId: undefined } : r)),
    }));
    return { startStepId: c.startStepId === removed ? (steps[0]?.id ?? "") : c.startStepId, steps };
  });

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-3">
          <Button variant="ghost" size="icon" asChild aria-label={tc("back")}><Link href="/scripts"><ArrowLeft /></Link></Button>
          <h1 className="text-xl font-semibold tracking-tight">{details.script.name}</h1>
          <Badge tone="primary">v{details.script.currentVersion}</Badge>
          {details.script.archived ? <Badge>{t("archived")}</Badge> : null}
        </div>
        {!readOnly ? (
          <Button variant="outline" onClick={() => archive.mutate()}>
            <Archive /> {details.script.archived ? t("unarchive") : t("archive")}
          </Button>
        ) : null}
      </div>

      <div className="grid gap-4 xl:grid-cols-[1fr_400px]">
        <div className="space-y-4">
          <Card>
            <CardContent className="grid gap-3 sm:grid-cols-2">
              <Field label={t("name")} htmlFor="script-name">
                <Input id="script-name" value={name} onChange={(e) => setName(e.target.value)} disabled={readOnly} maxLength={120} />
              </Field>
              <Field label={t("startStep")} htmlFor="script-start">
                <Select id="script-start" value={content.startStepId} disabled={readOnly}
                        onChange={(e) => setContent({ ...content, startStepId: e.target.value })}>
                  {content.steps.map((s) => <option key={s.id} value={s.id}>{s.title}</option>)}
                </Select>
              </Field>
              <div className="sm:col-span-2">
                <Field label={t("description")} htmlFor="script-description">
                  <Input id="script-description" value={description} onChange={(e) => setDescription(e.target.value)} disabled={readOnly} />
                </Field>
              </div>
            </CardContent>
          </Card>

          {content.steps.map((step, index) => (
            <StepEditor key={step.id} step={step} index={index} steps={content.steps} readOnly={readOnly}
                        isStart={step.id === content.startStepId}
                        onChange={(patch) => updateStep(index, patch)} onRemove={() => removeStep(index)} />
          ))}

          {!readOnly ? (
            <div className="flex flex-wrap items-end justify-between gap-3">
              <Button variant="outline" onClick={addStep}><Plus /> {t("addStep")}</Button>
              <div className="flex flex-1 flex-wrap items-end justify-end gap-2">
                <div className="min-w-60 max-w-sm flex-1">
                  <Field label={t("changeNote")} htmlFor="change-note">
                    <Input id="change-note" value={changeNote} onChange={(e) => setChangeNote(e.target.value)} maxLength={300} />
                  </Field>
                </div>
                <Button onClick={() => save.mutate()} disabled={save.isPending || !name.trim()}>{t("saveVersion")}</Button>
              </div>
            </div>
          ) : null}
        </div>

        <div className="space-y-4">
          <Card className="xl:sticky xl:top-6">
            <CardHeader><CardTitle>{t("preview")}</CardTitle></CardHeader>
            <CardContent>
              <ScriptRunner key={JSON.stringify(content)} content={content} vars={sampleVars} compact />
            </CardContent>
          </Card>

          <Card>
            <CardHeader><CardTitle>{t("versions")}</CardTitle></CardHeader>
            <CardContent className="p-0">
              <table className="w-full text-sm">
                <thead className="text-left text-xs text-muted-foreground">
                  <tr className="border-b">
                    <th className="px-4 py-2 font-medium">#</th>
                    <th className="px-2 py-2 font-medium">{t("calls")}</th>
                    <th className="px-2 py-2 font-medium">{t("contactRate")}</th>
                    <th className="px-2 py-2 font-medium">{t("positiveRate")}</th>
                  </tr>
                </thead>
                <tbody>
                  {details.versions.map((v) => {
                    const s = stats.data?.find((x) => x.versionNo === v.versionNo);
                    return (
                      <tr key={v.versionNo} className="border-b last:border-0">
                        <td className="px-4 py-2">
                          <button type="button" className="font-medium text-primary hover:underline" onClick={() => openVersion(v.versionNo)}>
                            v{v.versionNo}
                          </button>
                          <p className="text-xs text-muted-foreground">{formatDateTime(v.createdAt, locale)}</p>
                          {v.changeNote ? <p className="text-xs">{v.changeNote}</p> : null}
                        </td>
                        <td className="px-2 py-2 tabular-nums">{s?.calls ?? 0}</td>
                        <td className="px-2 py-2 tabular-nums">{s ? formatPercent(s.contactRate, locale) : "—"}</td>
                        <td className="px-2 py-2 tabular-nums">{s ? formatPercent(s.positiveRate, locale) : "—"}</td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </CardContent>
          </Card>

          {viewing ? (
            <Card>
              <CardHeader>
                <CardTitle>v{viewing.versionNo}</CardTitle>
                <div className="flex gap-2">
                  {!readOnly ? <Button size="sm" variant="outline" onClick={() => { setContent(viewing.content); setViewing(null); }}>{t("restore")}</Button> : null}
                  <Button size="sm" variant="ghost" onClick={() => setViewing(null)}>{tc("close")}</Button>
                </div>
              </CardHeader>
              <CardContent><ScriptRunner content={viewing.content} vars={sampleVars} compact /></CardContent>
            </Card>
          ) : null}
        </div>
      </div>
    </div>
  );
}

function StepEditor({ step, index, steps, readOnly, isStart, onChange, onRemove }: {
  step: ScriptStep; index: number; steps: ScriptStep[]; readOnly: boolean; isStart: boolean;
  onChange: (patch: Partial<ScriptStep>) => void; onRemove: () => void;
}) {
  const t = useTranslations("scripts");
  const tc = useTranslations("common");
  const bodyRef = useRef<HTMLTextAreaElement>(null);
  const insertVariable = (name: string) => {
    const el = bodyRef.current;
    const token = `{{${name}}}`;
    if (!el) return onChange({ body: step.body + token });
    const start = el.selectionStart ?? step.body.length;
    const end = el.selectionEnd ?? start;
    onChange({ body: step.body.slice(0, start) + token + step.body.slice(end) });
    requestAnimationFrame(() => { el.focus(); el.setSelectionRange(start + token.length, start + token.length); });
  };
  const setResponses = (responses: ScriptStep["responses"]) => onChange({ responses });

  return (
    <Card>
      <CardHeader>
        <CardTitle className="flex items-center gap-2">
          <span className="text-muted-foreground">{index + 1}.</span>
          {isStart ? <Badge tone="primary">{t("start")}</Badge> : null}
        </CardTitle>
        {!readOnly && steps.length > 1 ? (
          <Button variant="ghost" size="icon" aria-label={`${tc("delete")}: ${step.title}`} onClick={onRemove}><Trash2 /></Button>
        ) : null}
      </CardHeader>
      <CardContent className="space-y-3">
        <Field label={t("stepTitle")} htmlFor={`title-${step.id}`}>
          <Input id={`title-${step.id}`} value={step.title} disabled={readOnly} maxLength={120} onChange={(e) => onChange({ title: e.target.value })} />
        </Field>
        <Field label={t("stepBody")} htmlFor={`body-${step.id}`}>
          <Textarea id={`body-${step.id}`} ref={bodyRef} rows={4} value={step.body} disabled={readOnly} maxLength={5000}
                    onChange={(e) => onChange({ body: e.target.value })} />
        </Field>
        {!readOnly ? (
          <div className="flex flex-wrap items-center gap-1.5 text-xs">
            <span className="text-muted-foreground">{t("insertVariable")}:</span>
            {SCRIPT_VARIABLES.map((v) => (
              <button key={v} type="button" onClick={() => insertVariable(v)}
                      className="rounded border px-1.5 py-0.5 font-mono hover:bg-muted">{`{{${v}}}`}</button>
            ))}
          </div>
        ) : null}
        <div className="space-y-2">
          <p className="text-sm font-medium">{t("responses")}</p>
          {step.responses.map((r, i) => (
            <div key={i} className="flex flex-wrap gap-2">
              <Input className="h-8 min-w-40 flex-1" aria-label={t("responseLabel")} value={r.label} disabled={readOnly} maxLength={120}
                     onChange={(e) => setResponses(step.responses.map((x, j) => (j === i ? { ...x, label: e.target.value } : x)))} />
              <Select className="h-8 w-auto" aria-label={t("nextStep")} value={r.nextStepId ?? ""} disabled={readOnly}
                      onChange={(e) => setResponses(step.responses.map((x, j) => (j === i ? { ...x, nextStepId: e.target.value || undefined } : x)))}>
                <option value="">{t("endOfScript")}</option>
                {steps.filter((s) => s.id !== step.id).map((s) => <option key={s.id} value={s.id}>→ {s.title}</option>)}
              </Select>
              {!readOnly ? (
                <Button variant="ghost" size="icon" aria-label={`${tc("delete")}: ${r.label}`}
                        onClick={() => setResponses(step.responses.filter((_, j) => j !== i))}><Trash2 /></Button>
              ) : null}
            </div>
          ))}
          {!readOnly ? (
            <Button size="sm" variant="ghost" onClick={() => setResponses([...step.responses, { label: t("newResponse") }])}>
              <Plus /> {t("addResponse")}
            </Button>
          ) : null}
        </div>
      </CardContent>
    </Card>
  );
}
