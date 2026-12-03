"use client";

import {
  DndContext, DragOverlay, KeyboardSensor, PointerSensor, TouchSensor, useDraggable, useDroppable, useSensor, useSensors,
  type DragEndEvent, type DragStartEvent,
} from "@dnd-kit/core";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { CalendarDays, GripVertical, Plus } from "lucide-react";
import { useLocale, useTranslations } from "next-intl";
import { useState } from "react";
import { toast } from "sonner";
import { api } from "@/api/client";
import type { DealView, PipelineView, StageView } from "@/api/types";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent } from "@/components/ui/dialog";
import { Field, Input, Select } from "@/components/ui/input";
import { PageHeader, Skeleton, StatCard } from "@/components/ui/misc";
import { useCan, useCurrentWorkspace, useMembers, usePipelines } from "@/features/shared/hooks";
import { Link } from "@/i18n/navigation";
import { cn, formatDate, formatMoney } from "@/lib/utils";
import { useWorkspaceStore } from "@/stores/workspace";
import { DealDialog } from "./deal-dialog";

const KIND_STYLE: Record<StageView["kind"], string> = {
  OPEN: "border-t-primary",
  WON: "border-t-success",
  LOST: "border-t-danger",
};

export function PipelineBoard() {
  const t = useTranslations("pipeline");
  const ws = useWorkspaceStore((s) => s.workspaceId);
  const can = useCan();
  const { data: pipelines, isPending } = usePipelines();
  const { data: members = [] } = useMembers();
  const [pipelineId, setPipelineId] = useState<string | null>(null);
  const [ownerId, setOwnerId] = useState("");
  const [creating, setCreating] = useState(false);
  const pipeline = pipelines?.find((p) => p.id === pipelineId) ?? pipelines?.find((p) => p.isDefault) ?? pipelines?.[0];

  const dealsKey = ["deals", ws, pipeline?.id, ownerId];
  const deals = useQuery({
    queryKey: dealsKey,
    queryFn: () => api<DealView[]>(`/pipelines/${pipeline!.id}/deals`, { query: { ownerId: ownerId || undefined } }),
    enabled: !!pipeline,
  });

  if (isPending || !pipeline) return <Skeleton className="h-96" />;

  return (
    <div className="space-y-4">
      <PageHeader title={t("title")}>
        {pipelines && pipelines.length > 1 ? (
          <Select className="w-auto" aria-label={t("title")} value={pipeline.id} onChange={(e) => setPipelineId(e.target.value)}>
            {pipelines.map((p) => <option key={p.id} value={p.id}>{p.name}</option>)}
          </Select>
        ) : null}
        {can.viewTeam ? (
          <Select className="w-auto" aria-label={t("owner")} value={ownerId} onChange={(e) => setOwnerId(e.target.value)}>
            <option value="">{t("allOwners")}</option>
            {members.map((m) => <option key={m.userId} value={m.userId}>{m.fullName}</option>)}
          </Select>
        ) : null}
        {can.editLeads ? <Button onClick={() => setCreating(true)}><Plus /> {t("newDeal")}</Button> : null}
      </PageHeader>

      {deals.data ? (
        <>
          <Summary deals={deals.data} />
          <Board pipeline={pipeline} deals={deals.data} queryKey={dealsKey} readOnly={!can.editLeads} />
        </>
      ) : <Skeleton className="h-96" />}
      <p className="text-xs text-muted-foreground">{t("autoHint")}</p>

      <DealDialog open={creating} onOpenChange={setCreating} pipeline={pipeline} />
    </div>
  );
}

function Summary({ deals }: { deals: DealView[] }) {
  const t = useTranslations("pipeline");
  const locale = useLocale();
  const currency = useCurrentWorkspace()?.currency ?? "HUF";
  const open = deals.filter((d) => d.status === "OPEN");
  const won = deals.filter((d) => d.status === "WON");
  const sum = (list: DealView[], f: (d: DealView) => number) => list.reduce((acc, d) => acc + f(d), 0);
  return (
    <div className="grid gap-3 sm:grid-cols-2 xl:grid-cols-4">
      <StatCard label={t("openValue")} value={formatMoney(sum(open, (d) => d.value ?? 0), currency, locale)} hint={`${open.length}`} />
      <StatCard label={t("weightedValue")}
                value={formatMoney(sum(open, (d) => ((d.value ?? 0) * d.effectiveProbability) / 100), currency, locale)} />
      <StatCard label={t("wonValue")} value={formatMoney(sum(won, (d) => d.value ?? 0), currency, locale)} hint={`${won.length}`} tone="positive" />
      <StatCard label={t("collected")} value={formatMoney(sum(won, (d) => d.collectedRevenue), currency, locale)} />
    </div>
  );
}

function Board({ pipeline, deals, queryKey, readOnly }: {
  pipeline: PipelineView; deals: DealView[]; queryKey: unknown[]; readOnly: boolean;
}) {
  const t = useTranslations("pipeline");
  const queryClient = useQueryClient();
  const [active, setActive] = useState<DealView | null>(null);
  const [editing, setEditing] = useState<DealView | null>(null);
  const [losing, setLosing] = useState<{ deal: DealView; stageId: string } | null>(null);
  const sensors = useSensors(
    useSensor(PointerSensor, { activationConstraint: { distance: 6 } }),
    useSensor(TouchSensor, { activationConstraint: { delay: 200, tolerance: 8 } }),
    useSensor(KeyboardSensor),
  );

  const move = useMutation({
    mutationFn: (v: { deal: DealView; stageId: string; lostReason?: string }) =>
      api<DealView>(`/deals/${v.deal.id}/stage`, { method: "PATCH", body: { stageId: v.stageId, lostReason: v.lostReason } }),
    onMutate: async (v) => {
      await queryClient.cancelQueries({ queryKey });
      const previous = queryClient.getQueryData<DealView[]>(queryKey);
      const kind = pipeline.stages.find((s) => s.id === v.stageId)?.kind ?? "OPEN";
      queryClient.setQueryData<DealView[]>(queryKey, (list) =>
        list?.map((d) => (d.id === v.deal.id ? { ...d, stageId: v.stageId, status: kind } : d)));
      return { previous };
    },
    onError: (e, _v, ctx) => {
      queryClient.setQueryData(queryKey, ctx?.previous);
      toast.error((e as Error).message);
    },
    onSettled: () => queryClient.invalidateQueries({ queryKey: ["deals"] }),
  });

  const requestMove = (deal: DealView, stageId: string) => {
    if (deal.stageId === stageId) return;
    const stage = pipeline.stages.find((s) => s.id === stageId);
    if (stage?.kind === "LOST") setLosing({ deal, stageId });
    else move.mutate({ deal, stageId });
  };

  const onDragStart = (e: DragStartEvent) => setActive(deals.find((d) => d.id === e.active.id) ?? null);
  const onDragEnd = (e: DragEndEvent) => {
    setActive(null);
    const deal = deals.find((d) => d.id === e.active.id);
    if (deal && e.over) requestMove(deal, String(e.over.id));
  };

  return (
    <DndContext sensors={sensors} onDragStart={onDragStart} onDragEnd={onDragEnd} onDragCancel={() => setActive(null)}>
      <div className="-mx-4 flex snap-x gap-3 overflow-x-auto px-4 pb-3 md:mx-0 md:px-0" tabIndex={0}
           role="group" aria-label={t("title")}>
        {pipeline.stages.map((stage) => (
          <Column key={stage.id} stage={stage} deals={deals.filter((d) => d.stageId === stage.id)}
                  pipeline={pipeline} readOnly={readOnly} onOpen={setEditing} onMove={requestMove} />
        ))}
      </div>
      <DragOverlay>{active ? <DealCard deal={active} overlay /> : null}</DragOverlay>
      <DealDialog open={!!editing} onOpenChange={(o) => !o && setEditing(null)} pipeline={pipeline} deal={editing ?? undefined} />
      <LostDialog state={losing} onClose={() => setLosing(null)}
                  onConfirm={(reason) => { if (losing) move.mutate({ ...losing, lostReason: reason }); setLosing(null); }} />
      <span className="sr-only" aria-live="polite">{move.isPending ? t("move") : ""}</span>
    </DndContext>
  );
}

function Column({ stage, deals, pipeline, readOnly, onOpen, onMove }: {
  stage: StageView; deals: DealView[]; pipeline: PipelineView; readOnly: boolean;
  onOpen: (d: DealView) => void; onMove: (d: DealView, stageId: string) => void;
}) {
  const t = useTranslations("pipeline");
  const locale = useLocale();
  const currency = useCurrentWorkspace()?.currency ?? "HUF";
  const { setNodeRef, isOver } = useDroppable({ id: stage.id, disabled: readOnly });
  const total = deals.reduce((acc, d) => acc + (d.value ?? 0), 0);
  return (
    <section ref={setNodeRef} aria-label={stage.name}
             className={cn("flex w-72 shrink-0 snap-start flex-col rounded-lg border border-t-4 bg-muted/40",
               KIND_STYLE[stage.kind], isOver && "ring-2 ring-primary/50")}>
      <header className="flex items-baseline justify-between gap-2 px-3 py-2">
        <h2 className="text-sm font-semibold">{stage.name} <span className="font-normal text-muted-foreground">{deals.length}</span></h2>
        <span className="text-xs tabular-nums text-muted-foreground">{formatMoney(total, currency, locale)}</span>
      </header>
      <div className="flex min-h-24 flex-1 flex-col gap-2 px-2 pb-2">
        {deals.length === 0 ? <p className="py-6 text-center text-xs text-muted-foreground">{t("emptyColumn")}</p> : null}
        {deals.map((d) => (
          <DraggableDeal key={d.id} deal={d} disabled={readOnly} onOpen={() => onOpen(d)}
                         stages={pipeline.stages} onMove={(stageId) => onMove(d, stageId)} />
        ))}
      </div>
    </section>
  );
}

function DraggableDeal({ deal, disabled, onOpen, stages, onMove }: {
  deal: DealView; disabled: boolean; onOpen: () => void; stages: StageView[]; onMove: (stageId: string) => void;
}) {
  const t = useTranslations("pipeline");
  const { attributes, listeners, setNodeRef, isDragging } = useDraggable({ id: deal.id, disabled });
  return (
    <div ref={setNodeRef} className={cn(isDragging && "opacity-40")}>
      <DealCard deal={deal} onOpen={onOpen}
                handle={disabled ? null : (
                  <button type="button" className="cursor-grab touch-none rounded p-0.5 text-muted-foreground hover:bg-muted"
                          aria-label={`${t("move")}: ${deal.title}`} {...attributes} {...listeners}>
                    <GripVertical className="size-4" />
                  </button>
                )}
                footer={disabled ? null : (
                  // Accessible alternative to dragging, also handy on phones.
                  <Select className="mt-2 h-7 text-xs md:hidden" aria-label={`${t("stage")}: ${deal.title}`} value={deal.stageId}
                          onChange={(e) => onMove(e.target.value)}>
                    {stages.map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}
                  </Select>
                )} />
    </div>
  );
}

function DealCard({ deal, onOpen, handle, footer, overlay }: {
  deal: DealView; onOpen?: () => void; handle?: React.ReactNode; footer?: React.ReactNode; overlay?: boolean;
}) {
  const t = useTranslations("pipeline");
  const locale = useLocale();
  const { data: members = [] } = useMembers();
  const owner = members.find((m) => m.userId === deal.ownerId);
  const overdue = deal.status === "OPEN" && deal.expectedCloseDate && deal.expectedCloseDate < new Date().toISOString().slice(0, 10);
  return (
    <article className={cn("rounded-md border bg-card p-2.5 text-sm shadow-xs", overlay && "rotate-2 shadow-lg")}>
      <div className="flex items-start gap-1.5">
        {handle}
        <div className="min-w-0 flex-1">
          <button type="button" onClick={onOpen} className="block w-full truncate text-left font-medium hover:underline">
            {deal.title}
          </button>
          <Link href={`/leads/${deal.leadId}`} className="block truncate text-xs text-muted-foreground hover:underline">
            {deal.companyName}
          </Link>
        </div>
        {deal.status !== "OPEN" ? (
          <Badge tone={deal.status === "WON" ? "success" : "danger"}>{t(`status.${deal.status}`)}</Badge>
        ) : null}
      </div>
      <div className="mt-2 flex items-center justify-between gap-2 text-xs">
        <span className="font-semibold tabular-nums">
          {deal.value != null ? formatMoney(deal.value, deal.currency, locale) : "—"}
          <span className="ml-1 font-normal text-muted-foreground">{deal.effectiveProbability}%</span>
        </span>
        {deal.expectedCloseDate ? (
          <span className={cn("inline-flex items-center gap-1 text-muted-foreground", overdue && "text-danger")}>
            <CalendarDays className="size-3" aria-hidden />{formatDate(deal.expectedCloseDate, locale)}
          </span>
        ) : null}
      </div>
      {owner ? <p className="mt-1 truncate text-xs text-muted-foreground">{owner.fullName}</p> : null}
      {deal.status === "LOST" && deal.lostReason ? <p className="mt-1 text-xs text-danger">{deal.lostReason}</p> : null}
      {footer}
    </article>
  );
}

function LostDialog({ state, onClose, onConfirm }: {
  state: { deal: DealView } | null; onClose: () => void; onConfirm: (reason: string) => void;
}) {
  const t = useTranslations("pipeline");
  const tc = useTranslations("common");
  return (
    <Dialog open={!!state} onOpenChange={(o) => !o && onClose()}>
      {state ? (
        <DialogContent title={t("lostTitle")} description={state.deal.title}>
          <form className="space-y-3" onSubmit={(e) => {
            e.preventDefault();
            onConfirm(String(new FormData(e.currentTarget).get("reason") ?? ""));
          }}>
            <Field label={t("lostReason")} htmlFor="lost-reason"><Input id="lost-reason" name="reason" maxLength={500} autoFocus /></Field>
            <div className="flex justify-end gap-2">
              <Button type="button" variant="outline" onClick={onClose}>{tc("cancel")}</Button>
              <Button type="submit" variant="danger">{tc("save")}</Button>
            </div>
          </form>
        </DialogContent>
      ) : null}
    </Dialog>
  );
}
