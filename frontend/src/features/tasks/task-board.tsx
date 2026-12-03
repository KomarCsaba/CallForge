"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { CheckSquare, ExternalLink, Phone } from "lucide-react";
import { useLocale, useTranslations } from "next-intl";
import { api } from "@/api/client";
import type { TaskView, UpcomingTasks } from "@/api/types";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { EmptyState, PageHeader, Skeleton } from "@/components/ui/misc";
import { useCurrentWorkspace } from "@/features/shared/hooks";
import { Link } from "@/i18n/navigation";
import { cn, formatDateTime } from "@/lib/utils";
import { useWorkspaceStore } from "@/stores/workspace";

export function TaskBoard() {
  const t = useTranslations("tasks");
  const ws = useWorkspaceStore((s) => s.workspaceId);
  const { data, isPending } = useQuery({
    queryKey: ["tasks", ws, "upcoming"],
    queryFn: () => api<UpcomingTasks>("/tasks/upcoming", { query: { days: 14 } }),
    enabled: !!ws,
    refetchInterval: 60_000,
  });

  return (
    <div>
      <PageHeader title={t("title")} />
      {isPending || !data ? <Skeleton className="h-64" /> : (
        <div className="grid gap-4 lg:grid-cols-3">
          <Column title={t("overdue")} tasks={data.overdue} tone="danger" />
          <Column title={t("today")} tasks={data.today} />
          <Column title={t("later")} tasks={data.later} />
        </div>
      )}
    </div>
  );
}

function Column({ title, tasks, tone }: { title: string; tasks: TaskView[]; tone?: "danger" }) {
  const t = useTranslations("tasks");
  return (
    <Card>
      <CardHeader>
        <CardTitle className={cn(tone === "danger" && tasks.length > 0 && "text-danger")}>{title}</CardTitle>
        <Badge tone={tone === "danger" && tasks.length > 0 ? "danger" : "neutral"}>{tasks.length}</Badge>
      </CardHeader>
      <CardContent className="p-0">
        {tasks.length === 0 ? <EmptyState icon={<CheckSquare />} title={t("empty")} /> : (
          <ul className="divide-y">{tasks.map((task) => <TaskRow key={task.id} task={task} />)}</ul>
        )}
      </CardContent>
    </Card>
  );
}

function TaskRow({ task }: { task: TaskView }) {
  const t = useTranslations("tasks");
  const locale = useLocale();
  const workspace = useCurrentWorkspace();
  const queryClient = useQueryClient();
  const toggle = useMutation({
    mutationFn: () => api(`/tasks/${task.id}`, { method: "PATCH", body: { completed: !task.completedAt } }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ["tasks"] }),
  });
  const done = !!task.completedAt;
  return (
    <li className="flex items-start gap-3 px-4 py-3">
      <input type="checkbox" className="mt-1" checked={done} onChange={() => toggle.mutate()}
             aria-label={done ? t("reopen") : t("done")} />
      <div className="min-w-0 flex-1">
        <p className={cn("text-sm font-medium", done && "text-muted-foreground line-through")}>
          {task.type === "CALLBACK" ? <Phone className="mr-1 inline size-3.5 text-primary" aria-hidden /> : null}
          {task.title}
        </p>
        <p className={cn("text-xs text-muted-foreground", task.overdue && "text-danger")}>
          {t(`types.${task.type}`)} · {formatDateTime(task.dueAt, locale, workspace?.timezone)}
        </p>
      </div>
      {task.leadId ? (
        <Button variant="ghost" size="sm" asChild>
          <Link href={`/leads/${task.leadId}`}>{t("openLead")} <ExternalLink /></Link>
        </Button>
      ) : null}
    </li>
  );
}
