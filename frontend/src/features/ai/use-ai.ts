"use client";

import { useQuery } from "@tanstack/react-query";
import { useLocale } from "next-intl";
import { api } from "@/api/client";
import type { AiStatus } from "@/api/types";
import { useFeatures } from "@/features/shared/hooks";
import { useWorkspaceStore } from "@/stores/workspace";

/** Whether the AI assistant can be used in this workspace (on in the plan and configured on the server). */
export function useAiAvailable() {
  const ws = useWorkspaceStore((s) => s.workspaceId);
  const hasFeature = useFeatures();
  const status = useQuery({
    queryKey: ["ai-status", ws],
    queryFn: () => api<AiStatus>("/ai/status"),
    enabled: !!ws,
    staleTime: 5 * 60_000,
    retry: false,
  });
  return hasFeature("AI_ASSISTANT") && !!status.data?.enabled && !!status.data.configured;
}

/** The language the assistant should answer in: the UI language. */
export function useAiLanguage(): "hu" | "en" {
  return useLocale() === "en" ? "en" : "hu";
}

export async function copyText(text: string) {
  await navigator.clipboard.writeText(text);
}
