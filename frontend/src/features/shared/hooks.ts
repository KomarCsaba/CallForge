"use client";

import { useQuery } from "@tanstack/react-query";
import { api } from "@/api/client";
import type { CampaignView, MeResponse, MemberSummary, OutcomeView, PipelineView, WorkspaceSummary } from "@/api/types";
import { useWorkspaceStore } from "@/stores/workspace";

export const queryKeys = {
  me: ["me"] as const,
  members: (ws: string | null) => ["members", ws] as const,
  campaigns: (ws: string | null) => ["campaigns", ws] as const,
  outcomes: (ws: string | null) => ["outcomes", ws] as const,
  pipelines: (ws: string | null) => ["pipelines", ws] as const,
};

export function usePipelines() {
  const ws = useWorkspaceStore((s) => s.workspaceId);
  return useQuery({
    queryKey: queryKeys.pipelines(ws),
    queryFn: () => api<PipelineView[]>("/pipelines"),
    enabled: !!ws,
    staleTime: 5 * 60_000,
  });
}

export function useMe() {
  return useQuery({
    queryKey: queryKeys.me,
    queryFn: () => api<MeResponse>("/me", { workspace: false }),
    retry: false,
    staleTime: 60_000,
  });
}

/** The current workspace with the caller's role in it. */
export function useCurrentWorkspace(): WorkspaceSummary | undefined {
  const { data } = useMe();
  const workspaceId = useWorkspaceStore((s) => s.workspaceId);
  return data?.workspaces.find((w) => w.id === workspaceId) ?? data?.workspaces[0];
}

export function useMembers() {
  const ws = useWorkspaceStore((s) => s.workspaceId);
  return useQuery({
    queryKey: queryKeys.members(ws),
    queryFn: () => api<MemberSummary[]>("/workspace/members"),
    enabled: !!ws,
    staleTime: 60_000,
  });
}

export function useCampaigns() {
  const ws = useWorkspaceStore((s) => s.workspaceId);
  return useQuery({
    queryKey: queryKeys.campaigns(ws),
    queryFn: () => api<CampaignView[]>("/campaigns"),
    enabled: !!ws,
  });
}

export function useOutcomes() {
  const ws = useWorkspaceStore((s) => s.workspaceId);
  return useQuery({
    queryKey: queryKeys.outcomes(ws),
    queryFn: () => api<OutcomeView[]>("/call-outcomes"),
    enabled: !!ws,
    staleTime: 5 * 60_000,
  });
}

/** Features switched on for the current workspace (platform flags); everything counts as on until loaded. */
export function useFeatures() {
  const ws = useWorkspaceStore((s) => s.workspaceId);
  const { data } = useQuery({
    queryKey: ["features", ws],
    queryFn: () => api<Record<string, boolean>>("/workspace/features"),
    enabled: !!ws,
    staleTime: 5 * 60_000,
    retry: false,
  });
  return (key: string) => data?.[key] !== false;
}

/** Client-side mirror of the backend permission matrix, used only to hide unavailable actions. */
export function useCan() {
  const role = useCurrentWorkspace()?.role;
  const manager = role === "OWNER" || role === "ADMIN" || role === "MANAGER";
  return {
    manageCampaigns: manager,
    assignLeads: manager,
    manageMembers: role === "OWNER" || role === "ADMIN",
    manageBilling: role === "OWNER",
    manageWorkspace: role === "OWNER" || role === "ADMIN",
    makeCalls: !!role && role !== "VIEWER",
    editLeads: !!role && role !== "VIEWER",
    viewTeam: manager || role === "VIEWER",
  };
}
