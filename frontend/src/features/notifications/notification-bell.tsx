"use client";

import * as DropdownMenu from "@radix-ui/react-dropdown-menu";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Bell, CheckCheck } from "lucide-react";
import { useLocale, useTranslations } from "next-intl";
import { api } from "@/api/client";
import type { NotificationPage, NotificationView } from "@/api/types";
import { Button } from "@/components/ui/button";
import { Link, useRouter } from "@/i18n/navigation";
import { cn, formatDateTime } from "@/lib/utils";
import { useWorkspaceStore } from "@/stores/workspace";
import { useNotificationText } from "./notification-text";

export const notificationKeys = {
  recent: ["notifications", "recent"] as const,
  count: ["notifications", "count"] as const,
};

/** Opens a notification: marks it read and navigates, switching workspace when needed. */
export function useOpenNotification() {
  const router = useRouter();
  const queryClient = useQueryClient();
  const { workspaceId, setWorkspaceId } = useWorkspaceStore();
  return async (n: NotificationView) => {
    if (!n.readAt) {
      await api(`/notifications/${n.id}/read`, { method: "POST", workspace: false }).catch(() => undefined);
      void queryClient.invalidateQueries({ queryKey: ["notifications"] });
    }
    if (n.workspaceId !== workspaceId) {
      setWorkspaceId(n.workspaceId);
      void queryClient.invalidateQueries();
    }
    if (n.link) router.push(n.link);
  };
}

export function NotificationBell({ className }: { className?: string }) {
  const t = useTranslations("notifications");
  const locale = useLocale();
  const queryClient = useQueryClient();
  const text = useNotificationText();
  const open = useOpenNotification();
  const count = useQuery({
    queryKey: notificationKeys.count,
    queryFn: () => api<{ count: number }>("/notifications/unread-count", { workspace: false }),
  });
  const recent = useQuery({
    queryKey: notificationKeys.recent,
    queryFn: () => api<NotificationPage>("/notifications", { workspace: false, query: { size: 8 } }),
  });
  const readAll = useMutation({
    mutationFn: () => api("/notifications/read-all", { method: "POST", workspace: false }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ["notifications"] }),
  });
  const unread = count.data?.count ?? 0;

  return (
    <DropdownMenu.Root>
      <DropdownMenu.Trigger asChild>
        <Button variant="ghost" size="icon" className={cn("relative", className)}
                aria-label={unread > 0 ? t("bellUnread", { count: unread }) : t("bell")}>
          <Bell />
          {unread > 0 ? (
            <span className="absolute -right-0.5 -top-0.5 min-w-4 rounded-full bg-danger px-1 text-[10px] font-semibold leading-4 text-white"
                  data-testid="unread-count">
              {unread > 99 ? "99+" : unread}
            </span>
          ) : null}
        </Button>
      </DropdownMenu.Trigger>
      <DropdownMenu.Portal>
        <DropdownMenu.Content align="end" sideOffset={6}
                              className="z-50 w-[min(22rem,calc(100vw-1rem))] rounded-lg border bg-card p-1 shadow-lg">
          <div className="flex items-center justify-between px-2 py-1.5">
            <span className="text-sm font-medium">{t("title")}</span>
            {unread > 0 ? (
              <button type="button" className="flex items-center gap-1 text-xs text-primary hover:underline" onClick={() => readAll.mutate()}>
                <CheckCheck className="size-3.5" aria-hidden /> {t("markAllRead")}
              </button>
            ) : null}
          </div>
          <DropdownMenu.Separator className="my-1 h-px bg-border" />
          {recent.data?.items.length === 0 ? <p className="px-2 py-6 text-center text-sm text-muted-foreground">{t("empty")}</p> : null}
          {recent.data?.items.map((n) => (
            <DropdownMenu.Item key={n.id} onSelect={() => void open(n)}
                               className="flex cursor-pointer gap-2 rounded-md px-2 py-2 text-sm outline-none data-[highlighted]:bg-muted">
              <span className={cn("mt-1.5 size-2 shrink-0 rounded-full", n.readAt ? "bg-transparent" : "bg-primary")} aria-hidden />
              <span className="min-w-0">
                <span className={cn("block", !n.readAt && "font-medium")}>{text(n)}</span>
                <span className="text-xs text-muted-foreground">{formatDateTime(n.createdAt, locale)}</span>
              </span>
            </DropdownMenu.Item>
          ))}
          <DropdownMenu.Separator className="my-1 h-px bg-border" />
          <DropdownMenu.Item asChild>
            <Link href="/notifications" className="block rounded-md px-2 py-1.5 text-center text-sm text-primary outline-none data-[highlighted]:bg-muted">
              {t("viewAll")}
            </Link>
          </DropdownMenu.Item>
        </DropdownMenu.Content>
      </DropdownMenu.Portal>
    </DropdownMenu.Root>
  );
}
