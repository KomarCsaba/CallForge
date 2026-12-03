"use client";

import { useMutation, useQueryClient } from "@tanstack/react-query";
import { useTranslations } from "next-intl";
import { useEffect } from "react";
import { useForm } from "react-hook-form";
import { toast } from "sonner";
import { api } from "@/api/client";
import type { CampaignCommand, CampaignView } from "@/api/types";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent } from "@/components/ui/dialog";
import { Field, Input, Textarea } from "@/components/ui/input";
import { useMembers } from "@/features/shared/hooks";

interface FormValues {
  name: string;
  description: string;
  offerName: string;
  offerValue: string;
  callGoal: string;
  dailyCallGoal: string;
  revenueGoal: string;
  maxAttempts: string;
  retryDelayBusinessDays: string;
  memberIds: string[];
}

const num = (s: string) => (s.trim() === "" ? undefined : Number(s));

export function CampaignFormDialog({ open, onOpenChange, campaign, onSaved }: {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  campaign?: CampaignView;
  onSaved?: (c: CampaignView) => void;
}) {
  const t = useTranslations("campaigns");
  const tc = useTranslations("common");
  const queryClient = useQueryClient();
  const { data: members = [] } = useMembers();
  const form = useForm<FormValues>();

  useEffect(() => {
    if (!open) return;
    form.reset({
      name: campaign?.name ?? "",
      description: campaign?.description ?? "",
      offerName: campaign?.offerName ?? "",
      offerValue: campaign?.offerValue?.toString() ?? "",
      callGoal: campaign?.callGoal?.toString() ?? "",
      dailyCallGoal: campaign?.dailyCallGoal?.toString() ?? "",
      revenueGoal: campaign?.revenueGoal?.toString() ?? "",
      maxAttempts: String(campaign?.maxAttempts ?? 3),
      retryDelayBusinessDays: String(campaign?.retryDelayBusinessDays ?? 2),
      memberIds: campaign?.memberIds ?? [],
    });
  }, [open, campaign, form]);

  const save = useMutation({
    mutationFn: (v: FormValues) => {
      const body: CampaignCommand = {
        name: v.name,
        description: v.description || undefined,
        offerName: v.offerName || undefined,
        offerValue: num(v.offerValue),
        callGoal: num(v.callGoal),
        dailyCallGoal: num(v.dailyCallGoal),
        revenueGoal: num(v.revenueGoal),
        maxAttempts: num(v.maxAttempts),
        retryDelayBusinessDays: num(v.retryDelayBusinessDays),
        memberIds: v.memberIds,
      };
      return campaign
        ? api<CampaignView>(`/campaigns/${campaign.id}`, { method: "PUT", body })
        : api<CampaignView>("/campaigns", { method: "POST", body });
    },
    onSuccess: (c) => {
      queryClient.invalidateQueries({ queryKey: ["campaigns"] });
      queryClient.setQueryData(["campaign", c.id], c);
      toast.success(tc("saved"));
      onOpenChange(false);
      onSaved?.(c);
    },
    onError: (e) => toast.error((e as Error).message),
  });

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent title={campaign ? t("settings") : t("new")} className="max-w-2xl">
        <form onSubmit={form.handleSubmit((v) => save.mutate(v))} className="grid gap-3 sm:grid-cols-2">
          <div className="sm:col-span-2">
            <Field label={t("name")} htmlFor="name">
              <Input id="name" autoFocus {...form.register("name", { required: true })} />
            </Field>
          </div>
          <Field label={t("offerName")} htmlFor="offerName"><Input id="offerName" {...form.register("offerName")} /></Field>
          <Field label={t("offerValue")} htmlFor="offerValue"><Input id="offerValue" type="number" min={0} {...form.register("offerValue")} /></Field>
          <Field label={t("callGoal")} htmlFor="callGoal"><Input id="callGoal" type="number" min={0} {...form.register("callGoal")} /></Field>
          <Field label={t("dailyCallGoal")} htmlFor="dailyCallGoal"><Input id="dailyCallGoal" type="number" min={0} {...form.register("dailyCallGoal")} /></Field>
          <Field label={t("revenueGoal")} htmlFor="revenueGoal"><Input id="revenueGoal" type="number" min={0} {...form.register("revenueGoal")} /></Field>
          <Field label={t("maxAttempts")} htmlFor="maxAttempts"><Input id="maxAttempts" type="number" min={1} max={20} {...form.register("maxAttempts")} /></Field>
          <Field label={t("retryDelay")} htmlFor="retryDelay"><Input id="retryDelay" type="number" min={0} max={60} {...form.register("retryDelayBusinessDays")} /></Field>
          <div className="sm:col-span-2">
            <Field label={t("description")} htmlFor="description"><Textarea id="description" {...form.register("description")} /></Field>
          </div>
          <fieldset className="sm:col-span-2">
            <legend className="text-sm font-medium">{t("members")}</legend>
            <p className="mb-2 text-xs text-muted-foreground">{t("membersHint")}</p>
            <div className="grid gap-1.5 sm:grid-cols-2">
              {members.filter((m) => m.role !== "VIEWER").map((m) => (
                <label key={m.userId} className="flex items-center gap-2 text-sm">
                  <input type="checkbox" value={m.userId} {...form.register("memberIds")} /> {m.fullName}
                </label>
              ))}
            </div>
          </fieldset>
          <div className="flex justify-end gap-2 sm:col-span-2">
            <Button type="button" variant="ghost" onClick={() => onOpenChange(false)}>{tc("cancel")}</Button>
            <Button type="submit" disabled={save.isPending}>{campaign ? tc("save") : tc("create")}</Button>
          </div>
        </form>
      </DialogContent>
    </Dialog>
  );
}
