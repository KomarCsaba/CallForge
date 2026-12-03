"use client";

import { useInfiniteQuery, useMutation, useQueryClient } from "@tanstack/react-query";
import { Bell, CheckCheck } from "lucide-react";
import { useLocale, useTranslations } from "next-intl";
import { useState } from "react";
import { api } from "@/api/client";
import type { NotificationPage } from "@/api/types";
import { Button } from "@/components/ui/button";
import { Card } from "@/components/ui/card";
import { EmptyState, PageHeader, Skeleton } from "@/components/ui/misc";
import { cn, formatDateTime } from "@/lib/utils";
import { useOpenNotification } from "./notification-bell";
import { useNotificationText } from "./notification-text";

export function NotificationList() {
  const t = useTranslations("notifications");
  const locale = useLocale();
  const text = useNotificationText();
  const open = useOpenNotification();
  const queryClient = useQueryClient();
  const [unreadOnly, setUnreadOnly] = useState(false);
  const pages = useInfiniteQuery({
    queryKey: ["notifications", "list", unreadOnly],
    queryFn: ({ pageParam }) => api<NotificationPage>("/notifications", { workspace: false, query: { unreadOnly, page: pageParam, size: 30 } }),
    initialPageParam: 0,
    getNextPageParam: (last) => ((last.page + 1) * last.size < last.total ? last.page + 1 : undefined),
  });
  const readAll = useMutation({
    mutationFn: () => api("/notifications/read-all", { method: "POST", workspace: false }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ["notifications"] }),
  });
  const items = pages.data?.pages.flatMap((p) => p.items) ?? [];

  return (
    <div className="max-w-3xl space-y-5">
      <PageHeader title={t("title")}>
        <label className="flex items-center gap-2 text-sm">
          <input type="checkbox" className="size-4" checked={unreadOnly} onChange={(e) => setUnreadOnly(e.target.checked)} />
          {t("unreadOnly")}
        </label>
        <Button variant="outline" onClick={() => readAll.mutate()} disabled={readAll.isPending}><CheckCheck /> {t("markAllRead")}</Button>
      </PageHeader>
      {pages.isPending ? <Skeleton className="h-40" /> : items.length === 0 ? (
        <Card><EmptyState icon={<Bell />} title={t("empty")} /></Card>
      ) : (
        <Card>
          <ul className="divide-y">
            {items.map((n) => (
              <li key={n.id}>
                <button type="button" onClick={() => void open(n)} className="flex w-full gap-3 px-4 py-3 text-left text-sm hover:bg-muted/60">
                  <span className={cn("mt-1.5 size-2 shrink-0 rounded-full", n.readAt ? "bg-transparent" : "bg-primary")} aria-hidden />
                  <span className="min-w-0 flex-1">
                    <span className={cn("block", !n.readAt && "font-medium")}>{text(n)}</span>
                    <time className="text-xs text-muted-foreground" dateTime={n.createdAt}>{formatDateTime(n.createdAt, locale)}</time>
                  </span>
                  {!n.readAt ? <span className="sr-only">{t("unread")}</span> : null}
                </button>
              </li>
            ))}
          </ul>
        </Card>
      )}
      {pages.hasNextPage ? <Button variant="outline" onClick={() => pages.fetchNextPage()}>{t("loadMore")}</Button> : null}
    </div>
  );
}
