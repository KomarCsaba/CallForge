"use client";

import { useQuery } from "@tanstack/react-query";
import { useTranslations } from "next-intl";
import { useState } from "react";
import { api } from "@/api/client";
import type { CallScript, ObjectionView } from "@/api/types";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { cn } from "@/lib/utils";
import { useWorkspaceStore } from "@/stores/workspace";
import { ObjectionList, ScriptRunner } from "./script-runner";
import type { ScriptVars } from "./variables";

/** Script and objection library on the calling screen; remounts per lead so the script restarts. */
export function CallScriptPanel({ campaignId, vars, leadKey }: { campaignId: string; vars: ScriptVars; leadKey: string }) {
  const t = useTranslations("scripts");
  const ws = useWorkspaceStore((s) => s.workspaceId);
  const [tab, setTab] = useState<"script" | "objections">("script");
  const script = useQuery({
    queryKey: ["campaign-script", ws, campaignId],
    queryFn: async () => (await api<CallScript | undefined>(`/campaigns/${campaignId}/script`)) ?? null,
    staleTime: 5 * 60_000,
  });
  const objections = useQuery({
    queryKey: ["objections", ws],
    queryFn: () => api<ObjectionView[]>("/objections"),
    staleTime: 5 * 60_000,
  });
  if (script.data === null && (objections.data?.length ?? 0) === 0) return null;
  const showScript = tab === "script" && script.data;

  return (
    <Card>
      <CardHeader>
        <CardTitle>{script.data ? script.data.name : t("objections")}</CardTitle>
        <div className="flex gap-1 rounded-md bg-muted p-0.5 text-xs" role="tablist">
          {script.data ? (
            <button type="button" role="tab" aria-selected={tab === "script"} onClick={() => setTab("script")}
                    className={cn("rounded px-2 py-1", tab === "script" && "bg-card shadow-xs")}>{t("script")}</button>
          ) : null}
          <button type="button" role="tab" aria-selected={tab === "objections" || !script.data} onClick={() => setTab("objections")}
                  className={cn("rounded px-2 py-1", (tab === "objections" || !script.data) && "bg-card shadow-xs")}>{t("objections")}</button>
        </div>
      </CardHeader>
      <CardContent>
        {showScript ? <ScriptRunner key={leadKey} content={script.data!.content} vars={vars} />
          : <ObjectionList objections={objections.data ?? []} />}
      </CardContent>
    </Card>
  );
}
