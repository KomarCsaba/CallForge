"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useTranslations } from "next-intl";
import { useState } from "react";
import { toast } from "sonner";
import { api } from "@/api/client";
import type { BrandingView } from "@/api/types";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Field, Input, Textarea } from "@/components/ui/input";
import { useWorkspaceStore } from "@/stores/workspace";

export function BrandingCard() {
  const ws = useWorkspaceStore((s) => s.workspaceId);
  const query = useQuery({ queryKey: ["proposal-branding", ws], queryFn: () => api<BrandingView>("/proposal-branding"), enabled: !!ws });
  return query.data ? <BrandingForm key={JSON.stringify(query.data)} initial={query.data} /> : null;
}

const TEXT_FIELDS = ["companyName", "taxNumber", "email", "phone", "website"] as const;

function BrandingForm({ initial }: { initial: BrandingView }) {
  const t = useTranslations("proposals");
  const tc = useTranslations("common");
  const queryClient = useQueryClient();
  const [form, setForm] = useState<BrandingView>(initial);
  const save = useMutation({
    mutationFn: () => api<BrandingView>("/proposal-branding", { method: "PUT", body: form }),
    onSuccess: (d) => { queryClient.setQueryData(["proposal-branding", useWorkspaceStore.getState().workspaceId], d); toast.success(tc("saved")); },
    onError: (e) => toast.error((e as Error).message),
  });
  const text = (k: keyof BrandingView) => ({
    value: (form[k] as string | undefined) ?? "",
    onChange: (e: React.ChangeEvent<HTMLInputElement | HTMLTextAreaElement>) => setForm({ ...form, [k]: e.target.value || undefined }),
  });

  return (
    <Card>
      <CardHeader><CardTitle>{t("branding")}</CardTitle></CardHeader>
      <CardContent>
        <form className="grid gap-3 sm:grid-cols-2" onSubmit={(e) => { e.preventDefault(); save.mutate(); }}>
          {TEXT_FIELDS.map((k) => (
            <Field key={k} label={t(k)} htmlFor={`br-${k}`}><Input id={`br-${k}`} maxLength={200} {...text(k)} /></Field>
          ))}
          <Field label={t("accentColor")} htmlFor="br-accent">
            <div className="flex gap-2">
              <Input id="br-accent" {...text("accentColor")} pattern="#[0-9a-fA-F]{6}" placeholder="#2563eb" />
              <input type="color" aria-label={t("accentColor")} className="h-9 w-12 rounded border"
                     value={form.accentColor ?? "#2563eb"} onChange={(e) => setForm({ ...form, accentColor: e.target.value })} />
            </div>
          </Field>
          <div className="sm:col-span-2"><Field label={t("address")} htmlFor="br-address"><Input id="br-address" maxLength={500} {...text("address")} /></Field></div>
          <Field label={t("defaultVatRate")} htmlFor="br-vat">
            <Input id="br-vat" type="number" min={0} max={100} step="any" value={form.defaultVatRate ?? ""}
                   onChange={(e) => setForm({ ...form, defaultVatRate: e.target.value === "" ? undefined : Number(e.target.value) })} />
          </Field>
          <Field label={t("footerText")} htmlFor="br-footer"><Input id="br-footer" {...text("footerText")} /></Field>
          <div className="sm:col-span-2"><Field label={t("defaultTerms")} htmlFor="br-terms"><Textarea id="br-terms" rows={3} {...text("defaultTerms")} /></Field></div>
          <div className="flex justify-end sm:col-span-2"><Button type="submit" disabled={save.isPending}>{tc("save")}</Button></div>
        </form>
      </CardContent>
    </Card>
  );
}
