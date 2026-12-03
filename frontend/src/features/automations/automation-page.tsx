"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Pencil, Play, Plus, RotateCcw, Trash2, Workflow, X } from "lucide-react";
import { useLocale, useTranslations } from "next-intl";
import { useState } from "react";
import { toast } from "sonner";
import { api } from "@/api/client";
import {
  LEAD_STATUSES,
  type AutomationAction, type AutomationActionType, type AutomationCondition, type AutomationOperator, type AutomationRule,
  type AutomationRunPage, type AutomationRunStatus, type AutomationTrigger, type SaveAutomationRule,
} from "@/api/types";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Dialog, DialogContent } from "@/components/ui/dialog";
import { Field, Input, Select } from "@/components/ui/input";
import { EmptyState, PageHeader, Skeleton } from "@/components/ui/misc";
import { useCampaigns, useCan, useMembers, useOutcomes, usePipelines } from "@/features/shared/hooks";
import { formatDateTime } from "@/lib/utils";
import { useWorkspaceStore } from "@/stores/workspace";
import {
  ACTION_TYPES, DEAL_STATUSES, TEMPLATES, TRIGGER_FIELDS, TRIGGERS, defaultParams, needsValue, operatorsFor, template,
  type FieldKind, type TemplateKey,
} from "./model";

const RUN_TONE: Record<AutomationRunStatus, "neutral" | "primary" | "success" | "warning" | "danger"> = {
  QUEUED: "neutral", RUNNING: "primary", RETRYING: "warning", SUCCEEDED: "success", FAILED: "danger", SKIPPED: "neutral",
};

const emptyRule = (): SaveAutomationRule => ({
  name: "", description: "", enabled: true, trigger: "CALL_COMPLETED", conditions: [],
  actions: [{ type: "CREATE_TASK", params: defaultParams("CREATE_TASK") }],
});

export function AutomationPage() {
  const t = useTranslations("automations");
  const tc = useTranslations("common");
  const can = useCan();
  const ws = useWorkspaceStore((s) => s.workspaceId);
  const queryClient = useQueryClient();
  const rules = useQuery({ queryKey: ["automations", ws], queryFn: () => api<AutomationRule[]>("/automations"), enabled: !!ws });
  const [editing, setEditing] = useState<{ id?: string; rule: SaveAutomationRule } | null>(null);
  const invalidate = () => {
    void queryClient.invalidateQueries({ queryKey: ["automations"] });
    void queryClient.invalidateQueries({ queryKey: ["automation-runs"] });
  };
  const onError = (e: unknown) => toast.error((e as Error).message);
  const toggle = useMutation({
    mutationFn: (r: AutomationRule) => api(`/automations/${r.id}/enabled`, { method: "PUT", body: { enabled: !r.enabled } }),
    onSuccess: invalidate, onError,
  });
  const remove = useMutation({
    mutationFn: (id: string) => api(`/automations/${id}`, { method: "DELETE" }),
    onSuccess: () => { invalidate(); toast.success(t("deleted")); }, onError,
  });

  return (
    <div className="space-y-5">
      <PageHeader title={t("title")}>
        {can.manageCampaigns ? <Button onClick={() => setEditing({ rule: emptyRule() })}><Plus /> {t("new")}</Button> : null}
      </PageHeader>
      <p className="text-sm text-muted-foreground">{t("intro")}</p>

      {rules.isPending ? <Skeleton className="h-40" /> : rules.data?.length === 0 ? (
        <Card><EmptyState icon={<Workflow />} title={t("empty")} /></Card>
      ) : (
        <div className="grid gap-3 lg:grid-cols-2">
          {rules.data?.map((r) => (
            <Card key={r.id} data-testid="automation-rule">
              <CardContent className="space-y-2">
                <div className="flex items-start justify-between gap-2">
                  <div className="min-w-0">
                    <p className="font-medium">{r.name}</p>
                    <p className="text-xs text-muted-foreground">{t(`triggers.${r.trigger}`)}</p>
                  </div>
                  {can.manageCampaigns ? (
                    <label className="flex shrink-0 items-center gap-2 text-sm">
                      <input type="checkbox" className="size-4 accent-primary" checked={r.enabled}
                        aria-label={`${t("enabled")}: ${r.name}`} onChange={() => toggle.mutate(r)} />
                      {r.enabled ? t("enabled") : t("disabled")}
                    </label>
                  ) : <Badge tone={r.enabled ? "success" : "neutral"}>{r.enabled ? t("enabled") : t("disabled")}</Badge>}
                </div>
                {r.description ? <p className="text-sm text-muted-foreground">{r.description}</p> : null}
                <RuleSummary rule={r} />
                <div className="flex items-center justify-between gap-2 pt-1">
                  <p className="text-xs text-muted-foreground">
                    {t("stats", { runs: r.runCount, failures: r.failureCount })}
                  </p>
                  {can.manageCampaigns ? (
                    <div className="flex gap-1">
                      <Button variant="ghost" size="icon" aria-label={`${tc("edit")}: ${r.name}`}
                        onClick={() => setEditing({ id: r.id, rule: { ...r, version: r.version } })}><Pencil /></Button>
                      <Button variant="ghost" size="icon" aria-label={`${tc("delete")}: ${r.name}`}
                        onClick={() => window.confirm(t("confirmDelete")) && remove.mutate(r.id)}><Trash2 /></Button>
                    </div>
                  ) : null}
                </div>
              </CardContent>
            </Card>
          ))}
        </div>
      )}

      {can.manageCampaigns ? <Templates onPick={(rule) => setEditing({ rule })} /> : null}
      <RunHistory rules={rules.data ?? []} />

      {editing ? (
        <RuleEditor initial={editing.rule} id={editing.id} onClose={() => setEditing(null)}
          onSaved={() => { setEditing(null); invalidate(); toast.success(tc("saved")); }} />
      ) : null}
    </div>
  );
}

function RuleSummary({ rule }: { rule: AutomationRule }) {
  const t = useTranslations("automations");
  return (
    <div className="space-y-1 text-sm">
      {rule.conditions.length > 0 ? (
        <p><span className="text-muted-foreground">{t("when")} </span>
          {rule.conditions.map((c) => `${t(`fields.${c.field}`)} ${t(`operators.${c.op}`)}${c.value ? ` ${c.value}` : ""}`).join(` ${t("and")} `)}
        </p>
      ) : null}
      <p><span className="text-muted-foreground">{t("then")} </span>
        {rule.actions.map((a) => t(`actions.${a.type}`)).join(", ")}
      </p>
    </div>
  );
}

function Templates({ onPick }: { onPick: (rule: SaveAutomationRule) => void }) {
  const t = useTranslations("automations");
  const tt = useTranslations("automations.templates");
  return (
    <Card>
      <CardHeader><CardTitle>{t("templatesTitle")}</CardTitle></CardHeader>
      <CardContent className="grid gap-2 sm:grid-cols-2">
        {TEMPLATES.map((key: TemplateKey) => (
          <button key={key} type="button" onClick={() => onPick(template(key, (k) => tt(k)))}
            className="rounded-md border p-3 text-left transition-colors hover:border-primary/50 hover:bg-muted/40">
            <p className="font-medium">{tt(`${key}_name`)}</p>
            <p className="text-sm text-muted-foreground">{tt(`${key}_description`)}</p>
          </button>
        ))}
      </CardContent>
    </Card>
  );
}

// ---------------------------------------------------------------------------- editor

function RuleEditor({ initial, id, onClose, onSaved }: {
  initial: SaveAutomationRule; id?: string; onClose: () => void; onSaved: () => void;
}) {
  const t = useTranslations("automations");
  const tc = useTranslations("common");
  const [rule, setRule] = useState<SaveAutomationRule>(initial);
  const fields = TRIGGER_FIELDS[rule.trigger];
  const conditions = rule.conditions ?? [];
  const save = useMutation({
    mutationFn: () => id ? api(`/automations/${id}`, { method: "PUT", body: rule }) : api("/automations", { method: "POST", body: rule }),
    onSuccess: onSaved,
    onError: (e) => toast.error((e as Error).message),
  });
  const setCondition = (i: number, c: AutomationCondition) =>
    setRule({ ...rule, conditions: conditions.map((x, j) => (j === i ? c : x)) });
  const setAction = (i: number, a: AutomationAction) =>
    setRule({ ...rule, actions: rule.actions.map((x, j) => (j === i ? a : x)) });

  return (
    <Dialog open onOpenChange={(o) => !o && onClose()}>
      <DialogContent title={id ? t("editTitle") : t("newTitle")} className="max-w-2xl">
        <form className="space-y-4" onSubmit={(e) => { e.preventDefault(); save.mutate(); }}>
          <div className="grid gap-3 sm:grid-cols-2">
            <Field label={t("name")} htmlFor="rule-name">
              <Input id="rule-name" required maxLength={200} value={rule.name} onChange={(e) => setRule({ ...rule, name: e.target.value })} />
            </Field>
            <Field label={t("trigger")} htmlFor="rule-trigger">
              <Select id="rule-trigger" value={rule.trigger}
                onChange={(e) => setRule({ ...rule, trigger: e.target.value as AutomationTrigger, conditions: [] })}>
                {TRIGGERS.map((tr) => <option key={tr} value={tr}>{t(`triggers.${tr}`)}</option>)}
              </Select>
            </Field>
          </div>
          <Field label={t("description")} htmlFor="rule-description">
            <Input id="rule-description" maxLength={1000} value={rule.description ?? ""}
              onChange={(e) => setRule({ ...rule, description: e.target.value })} />
          </Field>

          <fieldset className="space-y-2">
            <legend className="text-sm font-medium">{t("conditions")}</legend>
            {conditions.length === 0 ? <p className="text-sm text-muted-foreground">{t("noConditions")}</p> : null}
            {conditions.map((c, i) => (
              <ConditionRow key={i} index={i} condition={c} fields={fields} onChange={(v) => setCondition(i, v)}
                onRemove={() => setRule({ ...rule, conditions: conditions.filter((_, j) => j !== i) })} />
            ))}
            {conditions.length < 10 ? (
              <Button type="button" variant="outline" size="sm" onClick={() => {
                const field = Object.keys(fields)[0] ?? "ownerId";
                setRule({ ...rule, conditions: [...conditions, { field, op: operatorsFor(fields[field] ?? "member")[0] ?? "EQUALS" }] });
              }}><Plus /> {t("addCondition")}</Button>
            ) : null}
          </fieldset>

          <fieldset className="space-y-2">
            <legend className="text-sm font-medium">{t("actionsTitle")}</legend>
            {rule.actions.map((a, i) => (
              <ActionRow key={i} index={i} action={a} onChange={(v) => setAction(i, v)}
                onRemove={rule.actions.length > 1 ? () => setRule({ ...rule, actions: rule.actions.filter((_, j) => j !== i) }) : undefined} />
            ))}
            {rule.actions.length < 5 ? (
              <Button type="button" variant="outline" size="sm" onClick={() =>
                setRule({ ...rule, actions: [...rule.actions, { type: "NOTIFY", params: defaultParams("NOTIFY") }] })}>
                <Plus /> {t("addAction")}
              </Button>
            ) : null}
            <p className="text-xs text-muted-foreground">{t("placeholdersHint")}</p>
          </fieldset>

          <label className="flex items-center gap-2 text-sm">
            <input type="checkbox" className="size-4 accent-primary" checked={rule.enabled}
              onChange={(e) => setRule({ ...rule, enabled: e.target.checked })} />
            {t("enabled")}
          </label>
          <div className="flex justify-end gap-2">
            <Button type="button" variant="ghost" onClick={onClose}>{tc("cancel")}</Button>
            <Button type="submit" disabled={save.isPending}>{tc("save")}</Button>
          </div>
        </form>
      </DialogContent>
    </Dialog>
  );
}

function ConditionRow({ index, condition, fields, onChange, onRemove }: {
  index: number; condition: AutomationCondition; fields: Record<string, FieldKind>;
  onChange: (c: AutomationCondition) => void; onRemove: () => void;
}) {
  const t = useTranslations("automations");
  const kind = fields[condition.field] ?? "number";
  return (
    <div className="grid gap-2 rounded-md border p-2 sm:grid-cols-[1fr_1fr_1.3fr_auto]">
      <Select aria-label={`${t("field")} ${index + 1}`} value={condition.field} onChange={(e) => {
        const field = e.target.value;
        onChange({ field, op: operatorsFor(fields[field] ?? "number")[0] ?? "EQUALS" });
      }}>
        {Object.keys(fields).map((f) => <option key={f} value={f}>{t(`fields.${f}`)}</option>)}
      </Select>
      <Select aria-label={`${t("operator")} ${index + 1}`} value={condition.op}
        onChange={(e) => onChange({ ...condition, op: e.target.value as AutomationOperator })}>
        {operatorsFor(kind).map((op) => <option key={op} value={op}>{t(`operators.${op}`)}</option>)}
      </Select>
      {needsValue(condition.op) ? (
        <ValueInput kind={kind} multiple={condition.op === "IN"} label={`${t("value")} ${index + 1}`}
          value={condition.value ?? ""} onChange={(value) => onChange({ ...condition, value })} />
      ) : <span />}
      <Button type="button" variant="ghost" size="icon" aria-label={`${t("removeCondition")} ${index + 1}`} onClick={onRemove}><X /></Button>
    </div>
  );
}

/** A value picker that suits the field: outcome codes, stages, members… IN takes comma-separated values. */
function ValueInput({ kind, multiple, label, value, onChange }: {
  kind: FieldKind; multiple: boolean; label: string; value: string; onChange: (v: string) => void;
}) {
  const locale = useLocale();
  const tStatus = useTranslations("status");
  const t = useTranslations("automations");
  const { data: outcomes = [] } = useOutcomes();
  const { data: pipelines = [] } = usePipelines();
  const { data: campaigns = [] } = useCampaigns();
  const { data: members = [] } = useMembers();
  let options: { value: string; label: string }[] | null = null;
  switch (kind) {
    case "outcome": options = outcomes.map((o) => ({ value: o.code, label: locale === "hu" ? o.labelHu : o.labelEn })); break;
    case "stage": options = pipelines.flatMap((p) => p.stages.map((s) => ({ value: s.id, label: `${p.name} › ${s.name}` }))); break;
    case "campaign": options = campaigns.map((c) => ({ value: c.id, label: c.name })); break;
    case "member": options = members.map((m) => ({ value: m.userId, label: m.fullName })); break;
    case "leadStatus": options = LEAD_STATUSES.map((s) => ({ value: s, label: tStatus(s) })); break;
    case "dealStatus": options = DEAL_STATUSES.map((s) => ({ value: s, label: t(`dealStatus.${s}`) })); break;
    default: options = null;
  }
  if (!options || multiple) {
    return <Input aria-label={label} required value={value} type={kind === "number" && !multiple ? "number" : "text"}
      placeholder={multiple && options ? options.slice(0, 2).map((o) => o.value).join(", ") : undefined}
      onChange={(e) => onChange(e.target.value)} />;
  }
  return (
    <Select aria-label={label} required value={value} onChange={(e) => onChange(e.target.value)}>
      <option value="" disabled>—</option>
      {options.map((o) => <option key={o.value} value={o.value}>{o.label}</option>)}
    </Select>
  );
}

function ActionRow({ index, action, onChange, onRemove }: {
  index: number; action: AutomationAction; onChange: (a: AutomationAction) => void; onRemove?: () => void;
}) {
  const t = useTranslations("automations");
  const tTask = useTranslations("tasks.types");
  const tStatus = useTranslations("status");
  const tPriority = useTranslations("priority");
  const { data: campaigns = [] } = useCampaigns();
  const { data: members = [] } = useMembers();
  const p = action.params ?? {};
  const set = (key: string, value: string) => onChange({ ...action, params: { ...p, [key]: value } });
  const n = index + 1;
  const person = (key: string) => (
    <Select aria-label={`${t(`params.${key}`)} ${n}`} value={p[key] ?? "owner"} onChange={(e) => set(key, e.target.value)}>
      <option value="owner">{t("people.owner")}</option>
      <option value="actor">{t("people.actor")}</option>
      {members.map((m) => <option key={m.userId} value={m.userId}>{m.fullName}</option>)}
    </Select>
  );

  return (
    <div className="space-y-2 rounded-md border p-2">
      <div className="flex items-center gap-2">
        <Select aria-label={`${t("actionType")} ${n}`} value={action.type}
          onChange={(e) => { const type = e.target.value as AutomationActionType; onChange({ type, params: defaultParams(type) }); }}>
          {ACTION_TYPES.map((a) => <option key={a} value={a}>{t(`actions.${a}`)}</option>)}
        </Select>
        {onRemove ? <Button type="button" variant="ghost" size="icon" aria-label={`${t("removeAction")} ${n}`} onClick={onRemove}><X /></Button> : null}
      </div>
      {action.type === "CREATE_TASK" ? (
        <div className="grid gap-2 sm:grid-cols-[2fr_1fr_6rem_1fr]">
          <Input aria-label={`${t("params.title")} ${n}`} required maxLength={300} placeholder={t("params.title")}
            value={p.title ?? ""} onChange={(e) => set("title", e.target.value)} />
          <Select aria-label={`${t("params.taskType")} ${n}`} value={p.taskType ?? "FOLLOW_UP"} onChange={(e) => set("taskType", e.target.value)}>
            {(["CALLBACK", "FOLLOW_UP", "TODO"] as const).map((x) => <option key={x} value={x}>{tTask(x)}</option>)}
          </Select>
          <Input aria-label={`${t("params.dueInHours")} ${n}`} type="number" min={0} max={8760} title={t("params.dueInHours")}
            value={p.dueInHours ?? "24"} onChange={(e) => set("dueInHours", e.target.value)} />
          {person("assignee")}
        </div>
      ) : action.type === "SET_LEAD_STATUS" ? (
        <Select aria-label={`${t("params.status")} ${n}`} value={p.status ?? ""} onChange={(e) => set("status", e.target.value)}>
          {LEAD_STATUSES.map((s) => <option key={s} value={s}>{tStatus(s)}</option>)}
        </Select>
      ) : action.type === "SET_LEAD_PRIORITY" ? (
        <Select aria-label={`${t("params.priority")} ${n}`} value={p.priority ?? "1"} onChange={(e) => set("priority", e.target.value)}>
          {(["0", "1", "2", "3"] as const).map((x) => <option key={x} value={x}>{tPriority(x)}</option>)}
        </Select>
      ) : action.type === "ADD_TO_CAMPAIGN" ? (
        <Select aria-label={`${t("params.campaignId")} ${n}`} required value={p.campaignId ?? ""} onChange={(e) => set("campaignId", e.target.value)}>
          <option value="" disabled>—</option>
          {campaigns.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
        </Select>
      ) : (
        <div className="grid gap-2 sm:grid-cols-[1fr_2fr]">
          {person("recipient")}
          <Input aria-label={`${t("params.message")} ${n}`} required maxLength={500} placeholder={t("params.message")}
            value={p.message ?? ""} onChange={(e) => set("message", e.target.value)} />
        </div>
      )}
    </div>
  );
}

// ---------------------------------------------------------------------------- run history

const RUN_STATUSES: AutomationRunStatus[] = ["QUEUED", "RUNNING", "RETRYING", "SUCCEEDED", "FAILED", "SKIPPED"];

function RunHistory({ rules }: { rules: AutomationRule[] }) {
  const t = useTranslations("automations");
  const locale = useLocale();
  const can = useCan();
  const ws = useWorkspaceStore((s) => s.workspaceId);
  const queryClient = useQueryClient();
  const [status, setStatus] = useState<AutomationRunStatus | "">("");
  const [ruleId, setRuleId] = useState("");
  const [page, setPage] = useState(0);
  const params = new URLSearchParams({ page: String(page), size: "20" });
  if (status) params.set("status", status);
  if (ruleId) params.set("ruleId", ruleId);
  const runs = useQuery({
    queryKey: ["automation-runs", ws, status, ruleId, page],
    queryFn: () => api<AutomationRunPage>(`/automation-runs?${params}`),
    enabled: !!ws,
    refetchInterval: 5_000,
  });
  const retry = useMutation({
    mutationFn: (id: string) => api(`/automation-runs/${id}/retry`, { method: "POST" }),
    onSuccess: () => { void queryClient.invalidateQueries({ queryKey: ["automation-runs"] }); toast.success(t("retryQueued")); },
    onError: (e) => toast.error((e as Error).message),
  });
  const total = runs.data?.total ?? 0;

  return (
    <Card>
      <CardHeader className="flex flex-row flex-wrap items-center justify-between gap-2">
        <CardTitle>{t("history")}</CardTitle>
        <div className="flex gap-2">
          <Select aria-label={t("filterRule")} value={ruleId} onChange={(e) => { setRuleId(e.target.value); setPage(0); }} className="w-44">
            <option value="">{t("allRules")}</option>
            {rules.map((r) => <option key={r.id} value={r.id}>{r.name}</option>)}
          </Select>
          <Select aria-label={t("filterStatus")} value={status} className="w-36"
            onChange={(e) => { setStatus(e.target.value as AutomationRunStatus | ""); setPage(0); }}>
            <option value="">{t("allStatuses")}</option>
            {RUN_STATUSES.map((s) => <option key={s} value={s}>{t(`runStatus.${s}`)}</option>)}
          </Select>
        </div>
      </CardHeader>
      <CardContent>
        {runs.isPending ? <Skeleton className="h-24" /> : total === 0 ? (
          <p className="text-sm text-muted-foreground">{t("noRuns")}</p>
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-sm">
              <thead className="text-left text-xs text-muted-foreground">
                <tr>
                  <th className="py-2 pr-3 font-medium">{t("time")}</th>
                  <th className="py-2 pr-3 font-medium">{t("rule")}</th>
                  <th className="py-2 pr-3 font-medium">{t("status")}</th>
                  <th className="py-2 pr-3 font-medium">{t("outcome")}</th>
                  <th className="py-2" />
                </tr>
              </thead>
              <tbody className="divide-y">
                {runs.data?.items.map((r) => (
                  <tr key={r.id} data-testid="automation-run">
                    <td className="whitespace-nowrap py-2 pr-3">{formatDateTime(r.createdAt, locale)}</td>
                    <td className="py-2 pr-3">
                      {r.ruleName}
                      {r.facts.company ? <span className="text-muted-foreground"> · {String(r.facts.company)}</span> : null}
                    </td>
                    <td className="py-2 pr-3">
                      <Badge tone={RUN_TONE[r.status]}>{t(`runStatus.${r.status}`)}</Badge>
                      {r.attempts > 1 ? <span className="ml-1 text-xs text-muted-foreground">×{r.attempts}</span> : null}
                    </td>
                    <td className="py-2 pr-3 text-muted-foreground">
                      {r.skipReason ? t(`skip.${r.skipReason}`)
                        : r.error ? <span className="text-danger">{r.error}</span>
                        : r.result?.join(" · ")}
                      {r.status === "RETRYING" && r.nextAttemptAt ? ` (${t("nextAttempt", { at: formatDateTime(r.nextAttemptAt, locale) })})` : null}
                    </td>
                    <td className="py-2 text-right">
                      {r.status === "FAILED" && can.manageCampaigns ? (
                        <Button variant="ghost" size="sm" onClick={() => retry.mutate(r.id)}><RotateCcw /> {t("retry")}</Button>
                      ) : r.status === "RUNNING" ? <Play className="ml-auto size-4 text-primary" aria-hidden /> : null}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
        {total > 20 ? (
          <div className="mt-3 flex items-center justify-end gap-2 text-sm">
            <Button variant="outline" size="sm" disabled={page === 0} onClick={() => setPage(page - 1)}>‹</Button>
            <span>{page + 1} / {Math.ceil(total / 20)}</span>
            <Button variant="outline" size="sm" disabled={(page + 1) * 20 >= total} onClick={() => setPage(page + 1)}>›</Button>
          </div>
        ) : null}
      </CardContent>
    </Card>
  );
}
