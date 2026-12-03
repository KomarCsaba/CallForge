"use client";

import { useQueryClient } from "@tanstack/react-query";
import { useEffect } from "react";
import type { NotificationView } from "@/api/types";

/**
 * Keeps one Server-Sent Events connection open while the app shell is mounted. New notifications
 * refresh the notification queries and call {@link onNotification}; workspace activity (e.g. a
 * colleague logged a call) refreshes the dashboard. EventSource reconnects by itself.
 */
export function useLiveEvents(workspaceId: string | null, onNotification: (n: NotificationView) => void) {
  const queryClient = useQueryClient();
  useEffect(() => {
    if (typeof EventSource === "undefined") return;
    const source = new EventSource("/api/v1/notifications/stream");
    const refreshNotifications = () => queryClient.invalidateQueries({ queryKey: ["notifications"] });
    source.addEventListener("ready", refreshNotifications);
    source.addEventListener("notification", (e) => {
      void refreshNotifications();
      try {
        onNotification(JSON.parse((e as MessageEvent<string>).data) as NotificationView);
      } catch {
        // ignore malformed payloads
      }
    });
    source.addEventListener("activity", (e) => {
      const { workspaceId: ws, topic } = JSON.parse((e as MessageEvent<string>).data) as { workspaceId: string; topic: string };
      if (ws !== workspaceId) return;
      if (topic === "calls") void queryClient.invalidateQueries({ queryKey: ["dashboard", ws] });
    });
    return () => source.close();
  }, [queryClient, workspaceId, onNotification]);
}
