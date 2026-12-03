"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { useTranslations } from "next-intl";
import { useForm } from "react-hook-form";
import { toast } from "sonner";
import { z } from "zod";
import { api } from "@/api/client";
import type { CreateLead, LeadDetails } from "@/api/types";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent } from "@/components/ui/dialog";
import { Field, Input, Textarea } from "@/components/ui/input";
import { useRouter } from "@/i18n/navigation";

const schema = z.object({
  companyName: z.string().trim().min(1).max(300),
  contactName: z.string().max(200).optional(),
  jobTitle: z.string().max(150).optional(),
  phone: z.string().max(50).optional(),
  email: z.union([z.literal(""), z.email()]).optional(),
  website: z.string().max(500).optional(),
  city: z.string().max(150).optional(),
  industry: z.string().max(150).optional(),
  estimatedValue: z.union([z.literal(""), z.coerce.number().nonnegative()]).optional(),
  notes: z.string().optional(),
});

type FormValues = z.input<typeof schema>;

export function CreateLeadDialog({ open, onOpenChange }: { open: boolean; onOpenChange: (open: boolean) => void }) {
  const t = useTranslations("leads");
  const tc = useTranslations("common");
  const router = useRouter();
  const queryClient = useQueryClient();
  const form = useForm<FormValues>({ resolver: zodResolver(schema) });
  const errors = form.formState.errors;

  const create = useMutation({
    mutationFn: (body: CreateLead) => api<LeadDetails>("/leads", { method: "POST", body }),
    onSuccess: (lead) => {
      toast.success(t("created"));
      queryClient.invalidateQueries({ queryKey: ["leads"] });
      form.reset();
      onOpenChange(false);
      router.push(`/leads/${lead.id}`);
    },
    onError: (e) => toast.error((e as Error).message),
  });

  const onSubmit = form.handleSubmit((raw) => {
    const v = schema.parse(raw);
    const blank = (s?: string) => (s && s.trim() ? s.trim() : undefined);
    create.mutate({
      companyName: v.companyName,
      contactName: blank(v.contactName),
      jobTitle: blank(v.jobTitle),
      phone: blank(v.phone),
      email: blank(v.email || undefined),
      website: blank(v.website),
      city: blank(v.city),
      industry: blank(v.industry),
      estimatedValue: v.estimatedValue === "" || v.estimatedValue === undefined ? undefined : v.estimatedValue,
      notes: blank(v.notes),
    });
  });

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent title={t("new")}>
        <form onSubmit={onSubmit} className="grid gap-3 sm:grid-cols-2" noValidate>
          <div className="sm:col-span-2">
            <Field label={t("company")} htmlFor="companyName" error={errors.companyName && t("company")}>
              <Input id="companyName" autoFocus aria-invalid={!!errors.companyName} {...form.register("companyName")} />
            </Field>
          </div>
          <Field label={t("contact")} htmlFor="contactName"><Input id="contactName" {...form.register("contactName")} /></Field>
          <Field label={t("jobTitle")} htmlFor="jobTitle"><Input id="jobTitle" {...form.register("jobTitle")} /></Field>
          <Field label={t("phone")} htmlFor="phone"><Input id="phone" type="tel" {...form.register("phone")} /></Field>
          <Field label={t("email")} htmlFor="email" error={errors.email && t("email")}>
            <Input id="email" type="email" {...form.register("email")} />
          </Field>
          <Field label={t("website")} htmlFor="website"><Input id="website" {...form.register("website")} /></Field>
          <Field label={t("city")} htmlFor="city"><Input id="city" {...form.register("city")} /></Field>
          <Field label={t("industry")} htmlFor="industry"><Input id="industry" {...form.register("industry")} /></Field>
          <Field label={t("value")} htmlFor="estimatedValue" error={errors.estimatedValue && t("value")}>
            <Input id="estimatedValue" type="number" min={0} step="any" {...form.register("estimatedValue")} />
          </Field>
          <div className="sm:col-span-2">
            <Field label={t("notes")} htmlFor="notes"><Textarea id="notes" {...form.register("notes")} /></Field>
          </div>
          <div className="flex justify-end gap-2 sm:col-span-2">
            <Button type="button" variant="ghost" onClick={() => onOpenChange(false)}>{tc("cancel")}</Button>
            <Button type="submit" disabled={create.isPending}>{tc("create")}</Button>
          </div>
        </form>
      </DialogContent>
    </Dialog>
  );
}
