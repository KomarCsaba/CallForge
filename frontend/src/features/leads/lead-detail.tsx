"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { ArrowLeft, Globe, Phone, Plus, Star } from "lucide-react";
import { useLocale, useTranslations } from "next-intl";
import { useEffect, useState } from "react";
import { useForm } from "react-hook-form";
import { toast } from "sonner";
import { api } from "@/api/client";
import type { CallView, LeadDetails, LeadStatus, TaskView, UpdateLead } from "@/api/types";
import { LEAD_STATUSES } from "@/api/types";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Field, Input, Select, Textarea } from "@/components/ui/input";
import { Skeleton } from "@/components/ui/misc";
import { outcomeLabel } from "@/features/calling/outcome-label";
import { useCan, useCurrentWorkspace, useFeatures, useMembers, useOutcomes } from "@/features/shared/hooks";
import { Link } from "@/i18n/navigation";
import { formatDateTime, formatDuration, toDateTimeLocal } from "@/lib/utils";
import { LeadAiCard } from "@/features/ai/lead-ai-card";
import { LeadEmailsCard } from "@/features/email/lead-emails-card";
import { LeadWebsiteCard } from "@/features/discovery/website-check";
import { LeadDealsCard } from "@/features/pipeline/lead-deals-card";
import { LeadProposalsCard } from "@/features/proposals/lead-proposals-card";
import { StatusBadge } from "./status-badge";

interface FormValues {
  companyName: string;
  industry: string;
  website: string;
  city: string;
  addressLine: string;
  status: LeadStatus;
  priority: string;
  estimatedValue: string;
  source: string;
  ownerId: string;
  doNotContact: boolean;
  notes: string;
  nextContactAt: string;
}

function toForm(lead: LeadDetails): FormValues {
  return {
    companyName: lead.company.name,
    industry: lead.company.industry ?? "",
    website: lead.company.website ?? "",
    city: lead.company.city ?? "",
    addressLine: lead.company.addressLine ?? "",
    status: lead.status,
    priority: String(lead.priority),
    estimatedValue: lead.estimatedValue == null ? "" : String(lead.estimatedValue),
    source: lead.source ?? "",
    ownerId: lead.ownerId ?? "",
    doNotContact: lead.doNotContact,
    notes: lead.notes ?? "",
    nextContactAt: lead.nextContactAt ? toDateTimeLocal(new Date(lead.nextContactAt)) : "",
  };
}

export function LeadDetail({ id }: { id: string }) {
  const t = useTranslations("leads");
  const tc = useTranslations("common");
  const ts = useTranslations("status");
  const tp = useTranslations("priority");
  const locale = useLocale();
  const queryClient = useQueryClient();
  const workspace = useCurrentWorkspace();
  const can = useCan();
  const hasFeature = useFeatures();
  const { data: members = [] } = useMembers();
  const { data: outcomes = [] } = useOutcomes();

  const lead = useQuery({ queryKey: ["lead", id], queryFn: () => api<LeadDetails>(`/leads/${id}`) });
  const calls = useQuery({ queryKey: ["lead-calls", id], queryFn: () => api<CallView[]>(`/leads/${id}/calls`) });
  const tasks = useQuery({ queryKey: ["lead-tasks", id], queryFn: () => api<TaskView[]>(`/leads/${id}/tasks`) });

  const form = useForm<FormValues>();
  useEffect(() => { if (lead.data) form.reset(toForm(lead.data)); }, [lead.data, form]);

  const save = useMutation({
    mutationFn: (v: FormValues) => {
      const blank = (s: string) => (s.trim() ? s.trim() : undefined);
      const body: UpdateLead = {
        companyName: v.companyName,
        industry: blank(v.industry),
        website: blank(v.website),
        city: blank(v.city),
        addressLine: blank(v.addressLine),
        country: lead.data?.company.country ?? undefined,
        size: lead.data?.company.size ?? undefined,
        status: v.status,
        priority: Number(v.priority),
        estimatedValue: v.estimatedValue === "" ? undefined : Number(v.estimatedValue),
        source: blank(v.source),
        ownerId: v.ownerId || undefined,
        doNotContact: v.doNotContact,
        notes: v.notes || undefined,
        nextContactAt: v.nextContactAt ? new Date(v.nextContactAt).toISOString() : undefined,
      };
      return api<LeadDetails>(`/leads/${id}`, { method: "PATCH", body });
    },
    onSuccess: (data) => {
      queryClient.setQueryData(["lead", id], data);
      queryClient.invalidateQueries({ queryKey: ["leads"] });
      toast.success(tc("saved"));
    },
    onError: (e) => toast.error((e as Error).message),
  });

  if (lead.isPending) return <Skeleton className="h-96" />;
  if (!lead.data) return <p className="text-sm text-muted-foreground">{tc("error")}</p>;
  const l = lead.data;
  const readOnly = !can.editLeads;

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-3">
          <Button variant="ghost" size="icon" asChild aria-label={tc("back")}><Link href="/leads"><ArrowLeft /></Link></Button>
          <div>
            <h1 className="text-xl font-semibold tracking-tight">{l.company.name}</h1>
            <div className="mt-0.5 flex items-center gap-2"><StatusBadge status={l.status} doNotContact={l.doNotContact} />
              {l.archivedAt ? <Badge>{t("archived")}</Badge> : null}</div>
          </div>
        </div>
        {l.company.website ? (
          <Button variant="outline" size="sm" asChild>
            <a href={l.company.website} target="_blank" rel="noopener noreferrer"><Globe /> {t("website")}</a>
          </Button>
        ) : null}
      </div>

      <div className="grid gap-4 lg:grid-cols-[1fr_360px]">
        <Card>
          <CardHeader><CardTitle>{t("details")}</CardTitle></CardHeader>
          <CardContent>
            <form onSubmit={form.handleSubmit((v) => save.mutate(v))} className="grid gap-3 sm:grid-cols-2">
              <fieldset disabled={readOnly} className="contents">
                <div className="sm:col-span-2">
                  <Field label={t("company")} htmlFor="companyName">
                    <Input id="companyName" {...form.register("companyName", { required: true })} />
                  </Field>
                </div>
                <Field label={t("status")} htmlFor="status">
                  <Select id="status" {...form.register("status")}>
                    {LEAD_STATUSES.map((s) => <option key={s} value={s}>{ts(s)}</option>)}
                  </Select>
                </Field>
                <Field label={t("priority")} htmlFor="priority">
                  <Select id="priority" {...form.register("priority")}>
                    {[0, 1, 2, 3].map((p) => <option key={p} value={p}>{tp(String(p) as "0")}</option>)}
                  </Select>
                </Field>
                <Field label={t("owner")} htmlFor="ownerId">
                  <Select id="ownerId" {...form.register("ownerId")} disabled={!can.assignLeads}>
                    <option value="">{tc("unassigned")}</option>
                    {members.map((m) => <option key={m.userId} value={m.userId}>{m.fullName}</option>)}
                  </Select>
                </Field>
                <Field label={`${t("value")} (${workspace?.currency ?? ""})`} htmlFor="estimatedValue">
                  <Input id="estimatedValue" type="number" min={0} step="any" {...form.register("estimatedValue")} />
                </Field>
                <Field label={t("industry")} htmlFor="industry"><Input id="industry" {...form.register("industry")} /></Field>
                <Field label={t("website")} htmlFor="website"><Input id="website" {...form.register("website")} /></Field>
                <Field label={t("city")} htmlFor="city"><Input id="city" {...form.register("city")} /></Field>
                <Field label={t("address")} htmlFor="addressLine"><Input id="addressLine" {...form.register("addressLine")} /></Field>
                <Field label={t("source")} htmlFor="source"><Input id="source" {...form.register("source")} /></Field>
                <Field label={t("nextContact")} htmlFor="nextContactAt">
                  <Input id="nextContactAt" type="datetime-local" {...form.register("nextContactAt")} />
                </Field>
                <div className="sm:col-span-2">
                  <Field label={t("notes")} htmlFor="notes"><Textarea id="notes" rows={4} {...form.register("notes")} /></Field>
                </div>
                <label className="flex items-center gap-2 text-sm sm:col-span-2">
                  <input type="checkbox" {...form.register("doNotContact")} /> {t("doNotContact")}
                </label>
              </fieldset>
              {!readOnly ? (
                <div className="flex justify-end sm:col-span-2">
                  <Button type="submit" disabled={save.isPending || !form.formState.isDirty}>{tc("save")}</Button>
                </div>
              ) : null}
            </form>
          </CardContent>
        </Card>

        <div className="space-y-4">
          <LeadAiCard lead={l} readOnly={readOnly} />
          <PhonesCard lead={l} readOnly={readOnly} />
          {hasFeature("LEAD_DISCOVERY") ? <LeadWebsiteCard lead={l} readOnly={readOnly} /> : null}
          <ContactsCard lead={l} readOnly={readOnly} />
          <LeadDealsCard leadId={l.id} leadName={l.company.name} readOnly={readOnly} />
          {hasFeature("PROPOSALS") ? <LeadProposalsCard leadId={l.id} leadName={l.company.name} readOnly={readOnly} /> : null}
          {hasFeature("EMAIL") ? <LeadEmailsCard lead={l} readOnly={readOnly} /> : null}
          <TasksCard leadId={l.id} tasks={tasks.data ?? []} readOnly={readOnly} />
        </div>
      </div>

      <Card>
        <CardHeader><CardTitle>{t("callHistory")}</CardTitle></CardHeader>
        <CardContent className="p-0">
          {!calls.data?.length ? <p className="p-4 text-sm text-muted-foreground">{t("noCalls")}</p> : (
            <ul className="divide-y text-sm">
              {calls.data.map((c) => (
                <li key={c.id} className="flex flex-wrap items-baseline gap-x-4 gap-y-1 px-4 py-2.5">
                  <span className="w-40 shrink-0 text-xs text-muted-foreground">{formatDateTime(c.startedAt, locale, workspace?.timezone)}</span>
                  <span className="font-medium">{outcomeLabel(outcomes, c.outcomeCode, locale) ?? "…"}</span>
                  <span className="text-xs tabular-nums text-muted-foreground">{c.phone}</span>
                  {c.durationSeconds != null ? <span className="text-xs tabular-nums text-muted-foreground">{formatDuration(c.durationSeconds)}</span> : null}
                  <span className="text-xs text-muted-foreground">{members.find((m) => m.userId === c.userId)?.fullName}</span>
                  {c.notes ? <p className="w-full text-muted-foreground">{c.notes}</p> : null}
                </li>
              ))}
            </ul>
          )}
        </CardContent>
      </Card>
    </div>
  );
}

function PhonesCard({ lead, readOnly }: { lead: LeadDetails; readOnly: boolean }) {
  const t = useTranslations("leads");
  const queryClient = useQueryClient();
  const [value, setValue] = useState("");
  const add = useMutation({
    mutationFn: () => api<LeadDetails>(`/leads/${lead.id}/phones`, { method: "POST", body: { value, primary: false } }),
    onSuccess: (data) => { queryClient.setQueryData(["lead", lead.id], data); setValue(""); },
    onError: (e) => toast.error((e as Error).message),
  });
  return (
    <Card>
      <CardHeader><CardTitle>{t("phones")}</CardTitle></CardHeader>
      <CardContent className="space-y-2">
        {lead.phones.map((p) => (
          <div key={p.id} className="flex items-center justify-between gap-2 text-sm">
            <a href={`tel:${p.e164 ?? p.rawValue}`} className="inline-flex items-center gap-1.5 tabular-nums hover:underline">
              <Phone className="size-3.5" /> {p.display}
            </a>
            <span className="flex gap-1">
              {p.primary ? <Badge tone="primary">{t("primary")}</Badge> : null}
              {!p.valid ? <Badge tone="danger">{t("invalid")}</Badge> : null}
              {p.suppressed ? <Badge tone="danger">{t("suppressed")}</Badge> : null}
            </span>
          </div>
        ))}
        {!readOnly ? (
          <form className="flex gap-2 pt-1" onSubmit={(e) => { e.preventDefault(); if (value.trim()) add.mutate(); }}>
            <Input type="tel" value={value} onChange={(e) => setValue(e.target.value)} placeholder={t("addPhone")} aria-label={t("addPhone")} />
            <Button type="submit" variant="outline" size="icon" aria-label={t("addPhone")} disabled={add.isPending}><Plus /></Button>
          </form>
        ) : null}
      </CardContent>
    </Card>
  );
}

function ContactsCard({ lead, readOnly }: { lead: LeadDetails; readOnly: boolean }) {
  const t = useTranslations("leads");
  const queryClient = useQueryClient();
  const [name, setName] = useState("");
  const [title, setTitle] = useState("");
  const add = useMutation({
    mutationFn: () => api(`/leads/${lead.id}/contacts`, {
      method: "POST", body: { fullName: name, jobTitle: title || undefined, decisionMaker: false, primary: false },
    }),
    onSuccess: () => { queryClient.invalidateQueries({ queryKey: ["lead", lead.id] }); setName(""); setTitle(""); },
    onError: (e) => toast.error((e as Error).message),
  });
  return (
    <Card>
      <CardHeader><CardTitle>{t("contacts")}</CardTitle></CardHeader>
      <CardContent className="space-y-2">
        {lead.contacts.map((c) => (
          <div key={c.id} className="text-sm">
            <p className="flex items-center gap-1.5 font-medium">
              {c.fullName}
              {c.id === lead.primaryContactId ? <Star className="size-3.5 text-warning" aria-label={t("primary")} /> : null}
              {c.decisionMaker ? <Badge tone="success">{t("decisionMaker")}</Badge> : null}
            </p>
            <p className="text-xs text-muted-foreground">{[c.jobTitle, c.email].filter(Boolean).join(" · ")}</p>
          </div>
        ))}
        {!readOnly ? (
          <form className="grid gap-2 pt-1" onSubmit={(e) => { e.preventDefault(); if (name.trim()) add.mutate(); }}>
            <Input value={name} onChange={(e) => setName(e.target.value)} placeholder={t("contact")} aria-label={t("contact")} />
            <div className="flex gap-2">
              <Input value={title} onChange={(e) => setTitle(e.target.value)} placeholder={t("jobTitle")} aria-label={t("jobTitle")} />
              <Button type="submit" variant="outline" size="icon" aria-label={t("addContact")} disabled={add.isPending}><Plus /></Button>
            </div>
          </form>
        ) : null}
      </CardContent>
    </Card>
  );
}

function TasksCard({ leadId, tasks, readOnly }: { leadId: string; tasks: TaskView[]; readOnly: boolean }) {
  const t = useTranslations("tasks");
  const locale = useLocale();
  const queryClient = useQueryClient();
  const [title, setTitle] = useState("");
  const [due, setDue] = useState(() => { const d = new Date(); d.setDate(d.getDate() + 1); d.setHours(10, 0, 0, 0); return toDateTimeLocal(d); });
  const invalidate = () => {
    queryClient.invalidateQueries({ queryKey: ["lead-tasks", leadId] });
    queryClient.invalidateQueries({ queryKey: ["tasks"] });
  };
  const add = useMutation({
    mutationFn: () => api("/tasks", { method: "POST", body: { leadId, type: "FOLLOW_UP", title, dueAt: new Date(due).toISOString() } }),
    onSuccess: () => { setTitle(""); invalidate(); },
    onError: (e) => toast.error((e as Error).message),
  });
  const toggle = useMutation({
    mutationFn: (task: TaskView) => api(`/tasks/${task.id}`, { method: "PATCH", body: { completed: !task.completedAt } }),
    onSuccess: invalidate,
  });
  return (
    <Card>
      <CardHeader><CardTitle>{t("title")}</CardTitle></CardHeader>
      <CardContent className="space-y-2">
        {tasks.map((task) => (
          <label key={task.id} className="flex items-start gap-2 text-sm">
            <input type="checkbox" className="mt-1" checked={!!task.completedAt} onChange={() => toggle.mutate(task)} disabled={readOnly} />
            <span className={task.completedAt ? "text-muted-foreground line-through" : ""}>
              {task.title}
              <span className={`block text-xs ${task.overdue ? "text-danger" : "text-muted-foreground"}`}>
                {t(`types.${task.type}`)} · {formatDateTime(task.dueAt, locale)}
              </span>
            </span>
          </label>
        ))}
        {!readOnly ? (
          <form className="grid gap-2 pt-1" onSubmit={(e) => { e.preventDefault(); if (title.trim()) add.mutate(); }}>
            <Input value={title} onChange={(e) => setTitle(e.target.value)} placeholder={t("new")} aria-label={t("taskTitle")} />
            <div className="flex gap-2">
              <Input type="datetime-local" value={due} onChange={(e) => setDue(e.target.value)} aria-label={t("due")} />
              <Button type="submit" variant="outline" size="icon" aria-label={t("new")} disabled={add.isPending}><Plus /></Button>
            </div>
          </form>
        ) : null}
      </CardContent>
    </Card>
  );
}
