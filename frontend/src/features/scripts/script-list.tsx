"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { FileText, Plus, Trash2 } from "lucide-react";
import { useLocale, useTranslations } from "next-intl";
import { useState } from "react";
import { toast } from "sonner";
import { api } from "@/api/client";
import type { ObjectionView, SaveObjection, ScriptDetails, ScriptSummary } from "@/api/types";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input, Textarea } from "@/components/ui/input";
import { EmptyState, PageHeader, Skeleton } from "@/components/ui/misc";
import { ScriptGeneratorButton } from "@/features/ai/script-generator";
import { useCampaigns, useCan } from "@/features/shared/hooks";
import { Link, useRouter } from "@/i18n/navigation";
import { formatDate } from "@/lib/utils";
import { useWorkspaceStore } from "@/stores/workspace";

export function ScriptList() {
  const t = useTranslations("scripts");
  const locale = useLocale();
  const router = useRouter();
  const can = useCan();
  const ws = useWorkspaceStore((s) => s.workspaceId);
  const { data: campaigns = [] } = useCampaigns();
  const scripts = useQuery({ queryKey: ["scripts", ws], queryFn: () => api<ScriptSummary[]>("/scripts"), enabled: !!ws });
  const create = useMutation({
    mutationFn: () => api<ScriptDetails>("/scripts", {
      method: "POST",
      body: {
        name: t("untitled"),
        content: { startStepId: "step1", steps: [{ id: "step1", title: t("firstStep"), body: t("firstStepBody"), responses: [] }] },
      },
    }),
    onSuccess: (s) => router.push(`/scripts/${s.script.id}`),
    onError: (e) => toast.error((e as Error).message),
  });
  const campaignName = (id: string) => campaigns.find((c) => c.id === id)?.name;

  return (
    <div className="space-y-5">
      <PageHeader title={t("title")}>
        {can.manageCampaigns ? (
          <div className="flex gap-2">
            <ScriptGeneratorButton />
            <Button onClick={() => create.mutate()} disabled={create.isPending}><Plus /> {t("new")}</Button>
          </div>
        ) : null}
      </PageHeader>
      {scripts.isPending ? <Skeleton className="h-40" /> : scripts.data?.length === 0 ? (
        <Card><EmptyState icon={<FileText />} title={t("empty")} /></Card>
      ) : (
        <div className="grid gap-3 sm:grid-cols-2 xl:grid-cols-3">
          {scripts.data?.map((s) => (
            <Link key={s.id} href={`/scripts/${s.id}`} className="block">
              <Card className="h-full transition-colors hover:border-primary/50">
                <CardContent className="space-y-2">
                  <div className="flex items-start justify-between gap-2">
                    <p className="font-medium">{s.name}</p>
                    {s.archived ? <Badge>{t("archived")}</Badge> : <Badge tone="primary">v{s.currentVersion}</Badge>}
                  </div>
                  {s.description ? <p className="line-clamp-2 text-sm text-muted-foreground">{s.description}</p> : null}
                  <p className="text-xs text-muted-foreground">
                    {s.campaignIds.length > 0 ? s.campaignIds.map(campaignName).filter(Boolean).join(", ") : t("noCampaign")}
                    {" · "}{formatDate(s.updatedAt, locale)}
                  </p>
                </CardContent>
              </Card>
            </Link>
          ))}
        </div>
      )}
      <ObjectionManager />
    </div>
  );
}

function ObjectionManager() {
  const t = useTranslations("scripts");
  const tc = useTranslations("common");
  const can = useCan();
  const ws = useWorkspaceStore((s) => s.workspaceId);
  const queryClient = useQueryClient();
  const objections = useQuery({ queryKey: ["objections", ws], queryFn: () => api<ObjectionView[]>("/objections"), enabled: !!ws });
  const invalidate = () => queryClient.invalidateQueries({ queryKey: ["objections"] });
  const onError = (e: unknown) => toast.error((e as Error).message);
  const save = useMutation({
    mutationFn: (v: { id?: string; body: SaveObjection }) =>
      v.id ? api(`/objections/${v.id}`, { method: "PUT", body: v.body }) : api("/objections", { method: "POST", body: v.body }),
    onSuccess: () => { invalidate(); toast.success(tc("saved")); }, onError,
  });
  const remove = useMutation({ mutationFn: (id: string) => api(`/objections/${id}`, { method: "DELETE" }), onSuccess: invalidate, onError });
  const [draft, setDraft] = useState<SaveObjection>({ objection: "", response: "", category: "" });

  return (
    <Card>
      <CardHeader><CardTitle>{t("objections")}</CardTitle></CardHeader>
      <CardContent className="space-y-3">
        <p className="text-sm text-muted-foreground">{t("objectionsHint")}</p>
        <ul className="divide-y rounded-md border">
          {objections.data?.map((o) => (
            <li key={o.id} className="grid gap-2 p-3 sm:grid-cols-[1fr_1.5fr_8rem_auto]">
              {can.manageCampaigns ? (
                <>
                  <Input defaultValue={o.objection} aria-label={t("objection")} onBlur={(e) => e.target.value !== o.objection
                    && save.mutate({ id: o.id, body: { ...o, objection: e.target.value } })} />
                  <Textarea defaultValue={o.response} rows={2} aria-label={t("response")} onBlur={(e) => e.target.value !== o.response
                    && save.mutate({ id: o.id, body: { ...o, response: e.target.value } })} />
                  <Input defaultValue={o.category ?? ""} aria-label={t("category")} onBlur={(e) => e.target.value !== (o.category ?? "")
                    && save.mutate({ id: o.id, body: { ...o, category: e.target.value } })} />
                  <Button variant="ghost" size="icon" aria-label={`${tc("delete")}: ${o.objection}`} onClick={() => remove.mutate(o.id)}><Trash2 /></Button>
                </>
              ) : (
                <>
                  <p className="font-medium">{o.objection}</p>
                  <p className="text-sm text-muted-foreground sm:col-span-3">{o.response}</p>
                </>
              )}
            </li>
          ))}
        </ul>
        {can.manageCampaigns ? (
          <form className="grid gap-2 sm:grid-cols-[1fr_1.5fr_8rem_auto]" onSubmit={(e) => {
            e.preventDefault();
            save.mutate({ body: draft }, { onSuccess: () => setDraft({ objection: "", response: "", category: "" }) });
          }}>
            <Input placeholder={t("objection")} aria-label={t("objection")} value={draft.objection} required
                   onChange={(e) => setDraft({ ...draft, objection: e.target.value })} />
            <Textarea placeholder={t("response")} aria-label={t("response")} rows={2} value={draft.response} required
                      onChange={(e) => setDraft({ ...draft, response: e.target.value })} />
            <Input placeholder={t("category")} aria-label={t("category")} value={draft.category ?? ""}
                   onChange={(e) => setDraft({ ...draft, category: e.target.value })} />
            <Button type="submit" variant="outline" disabled={save.isPending}><Plus /> {tc("create")}</Button>
          </form>
        ) : null}
      </CardContent>
    </Card>
  );
}
