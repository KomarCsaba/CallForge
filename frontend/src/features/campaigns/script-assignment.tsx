"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useTranslations } from "next-intl";
import { toast } from "sonner";
import { api } from "@/api/client";
import type { CallScript, ScriptSummary } from "@/api/types";
import { Card, CardContent } from "@/components/ui/card";
import { Label, Select } from "@/components/ui/input";
import { Link } from "@/i18n/navigation";
import { useWorkspaceStore } from "@/stores/workspace";

export function ScriptAssignment({ campaignId, readOnly }: { campaignId: string; readOnly: boolean }) {
  const t = useTranslations("scripts");
  const tc = useTranslations("common");
  const ws = useWorkspaceStore((s) => s.workspaceId);
  const queryClient = useQueryClient();
  const current = useQuery({
    queryKey: ["campaign-script", ws, campaignId],
    queryFn: async () => (await api<CallScript | undefined>(`/campaigns/${campaignId}/script`)) ?? null,
  });
  const scripts = useQuery({ queryKey: ["scripts", ws], queryFn: () => api<ScriptSummary[]>("/scripts"), enabled: !readOnly });
  const assign = useMutation({
    mutationFn: (scriptId: string) => api(`/campaigns/${campaignId}/script`, { method: "PUT", body: { scriptId: scriptId || null } }),
    onSuccess: () => { queryClient.invalidateQueries({ queryKey: ["campaign-script"] }); queryClient.invalidateQueries({ queryKey: ["scripts"] });
      toast.success(tc("saved")); },
    onError: (e) => toast.error((e as Error).message),
  });
  return (
    <Card>
      <CardContent className="flex flex-wrap items-center gap-3">
        <Label htmlFor="campaign-script">{t("assign")}</Label>
        {readOnly ? (
          <span className="text-sm">{current.data?.name ?? t("noScript")}</span>
        ) : (
          <Select id="campaign-script" className="w-auto min-w-56" value={current.data?.scriptId ?? ""}
                  onChange={(e) => assign.mutate(e.target.value)} disabled={assign.isPending || current.isPending}>
            <option value="">{t("noScript")}</option>
            {scripts.data?.filter((s) => !s.archived).map((s) => <option key={s.id} value={s.id}>{s.name} (v{s.currentVersion})</option>)}
          </Select>
        )}
        {current.data ? <Link href={`/scripts/${current.data.scriptId}`} className="text-sm text-primary hover:underline">{t("script")} →</Link> : null}
      </CardContent>
    </Card>
  );
}
