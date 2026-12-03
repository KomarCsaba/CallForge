"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { useQueryClient } from "@tanstack/react-query";
import { useLocale, useTranslations } from "next-intl";
import { useState } from "react";
import { useForm } from "react-hook-form";
import { z } from "zod";
import { api, ApiError } from "@/api/client";
import type { MeResponse, UserSummary } from "@/api/types";
import { Button } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { Field, Input } from "@/components/ui/input";
import { Link, useRouter } from "@/i18n/navigation";
import { useWorkspaceStore } from "@/stores/workspace";

const loginSchema = z.object({
  email: z.email(),
  password: z.string().min(1),
});

interface LoginResponse { user?: UserSummary; mfaRequired: boolean }

/** Maps auth errors (bad credentials, lockout, rate limit) to a translated message. */
function authError(e: unknown, t: (key: string, values?: Record<string, number>) => string): string {
  if (e instanceof ApiError) {
    if (e.status === 401) return t("invalidCredentials");
    if (e.code === "account-locked") return t("locked");
    if (e.code === "account-disabled") return t("disabled");
    if (e.status === 429) return t("rateLimited");
  }
  return (e as Error).message;
}

export function LoginForm() {
  const t = useTranslations("auth");
  const router = useRouter();
  const queryClient = useQueryClient();
  const [error, setError] = useState<string | null>(null);
  const [mfa, setMfa] = useState(false);
  const form = useForm<z.infer<typeof loginSchema>>({ resolver: zodResolver(loginSchema) });

  const done = () => {
    queryClient.clear();
    router.replace("/dashboard");
  };

  const onSubmit = form.handleSubmit(async (values) => {
    setError(null);
    try {
      const res = await api<LoginResponse>("/auth/login", { method: "POST", body: values, workspace: false });
      if (res.mfaRequired) setMfa(true);
      else done();
    } catch (e) {
      setError(authError(e, t));
    }
  });

  if (mfa) return <MfaForm onDone={done} onRestart={() => { setMfa(false); form.resetField("password"); }} />;

  return (
    <Card>
      <CardContent className="space-y-4 p-6">
        <h1 className="text-lg font-semibold">{t("loginTitle")}</h1>
        <form onSubmit={onSubmit} className="space-y-4" noValidate>
          <Field label={t("email")} htmlFor="email" error={form.formState.errors.email && t("email")}>
            <Input id="email" type="email" autoComplete="email" autoFocus {...form.register("email")} />
          </Field>
          <Field label={t("password")} htmlFor="password">
            <Input id="password" type="password" autoComplete="current-password" {...form.register("password")} />
          </Field>
          {error ? <p role="alert" className="text-sm text-danger">{error}</p> : null}
          <Button type="submit" className="w-full" disabled={form.formState.isSubmitting}>{t("login")}</Button>
        </form>
        <p className="text-center text-sm text-muted-foreground">
          {t("noAccount")} <Link href="/signup" className="font-medium text-primary hover:underline">{t("signup")}</Link>
        </p>
      </CardContent>
    </Card>
  );
}

function MfaForm({ onDone, onRestart }: { onDone: () => void; onRestart: () => void }) {
  const t = useTranslations("auth");
  const [recovery, setRecovery] = useState(false);
  const [value, setValue] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const submit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    setBusy(true);
    try {
      await api<LoginResponse>("/auth/login/mfa", {
        method: "POST", workspace: false, body: recovery ? { recoveryCode: value } : { code: value },
      });
      onDone();
    } catch (err) {
      setError(err instanceof ApiError && err.status === 401 ? t("invalidCode") : authError(err, t));
      setValue("");
    } finally {
      setBusy(false);
    }
  };

  return (
    <Card>
      <CardContent className="space-y-4 p-6">
        <h1 className="text-lg font-semibold">{t("mfaTitle")}</h1>
        <p className="text-sm text-muted-foreground">{recovery ? t("recoveryHint") : t("mfaHint")}</p>
        <form onSubmit={submit} className="space-y-4">
          <Field label={recovery ? t("recoveryCode") : t("code")} htmlFor="mfa-code">
            <Input id="mfa-code" key={recovery ? "r" : "c"} autoFocus required value={value} onChange={(e) => setValue(e.target.value)}
                   autoComplete="one-time-code" inputMode={recovery ? "text" : "numeric"}
                   pattern={recovery ? undefined : "[0-9 ]{6,7}"} maxLength={recovery ? 20 : 7} />
          </Field>
          {error ? <p role="alert" className="text-sm text-danger">{error}</p> : null}
          <Button type="submit" className="w-full" disabled={busy}>{t("verify")}</Button>
        </form>
        <div className="flex justify-between text-sm">
          <button type="button" className="text-primary hover:underline" onClick={() => { setRecovery(!recovery); setValue(""); setError(null); }}>
            {recovery ? t("useApp") : t("useRecovery")}
          </button>
          <button type="button" className="text-muted-foreground hover:underline" onClick={onRestart}>{t("back")}</button>
        </div>
      </CardContent>
    </Card>
  );
}

const signupSchema = z.object({
  fullName: z.string().trim().min(1).max(200),
  workspaceName: z.string().trim().min(1).max(200),
  email: z.email(),
  password: z.string().min(10).max(128),
});

export function SignupForm() {
  const t = useTranslations("auth");
  const locale = useLocale();
  const router = useRouter();
  const queryClient = useQueryClient();
  const setWorkspaceId = useWorkspaceStore((s) => s.setWorkspaceId);
  const [error, setError] = useState<string | null>(null);
  const form = useForm<z.infer<typeof signupSchema>>({ resolver: zodResolver(signupSchema) });
  const errors = form.formState.errors;

  const onSubmit = form.handleSubmit(async (values) => {
    setError(null);
    try {
      const me = await api<MeResponse>("/signup", { method: "POST", body: { ...values, locale }, workspace: false });
      setWorkspaceId(me.workspaces[0]?.id ?? null);
      queryClient.setQueryData(["me"], me);
      router.replace("/dashboard");
    } catch (e) {
      setError(e instanceof ApiError && e.status === 409 ? t("emailTaken") : (e as Error).message);
    }
  });

  return (
    <Card>
      <CardContent className="space-y-4 p-6">
        <h1 className="text-lg font-semibold">{t("signupTitle")}</h1>
        <form onSubmit={onSubmit} className="space-y-4" noValidate>
          <Field label={t("fullName")} htmlFor="fullName" error={errors.fullName && t("fullName")}>
            <Input id="fullName" autoComplete="name" autoFocus aria-invalid={!!errors.fullName} {...form.register("fullName")} />
          </Field>
          <Field label={t("workspaceName")} htmlFor="workspaceName" error={errors.workspaceName && t("workspaceName")}>
            <Input id="workspaceName" autoComplete="organization" aria-invalid={!!errors.workspaceName} {...form.register("workspaceName")} />
          </Field>
          <Field label={t("email")} htmlFor="email" error={errors.email && t("email")}>
            <Input id="email" type="email" autoComplete="email" aria-invalid={!!errors.email} {...form.register("email")} />
          </Field>
          <Field label={t("password")} htmlFor="password" hint={t("passwordHint")}
                 error={errors.password && t("passwordHint")}>
            <Input id="password" type="password" autoComplete="new-password" aria-invalid={!!errors.password} {...form.register("password")} />
          </Field>
          {error ? <p role="alert" className="text-sm text-danger">{error}</p> : null}
          <Button type="submit" className="w-full" disabled={form.formState.isSubmitting}>{t("signup")}</Button>
        </form>
        <p className="text-center text-sm text-muted-foreground">
          {t("haveAccount")} <Link href="/login" className="font-medium text-primary hover:underline">{t("login")}</Link>
        </p>
      </CardContent>
    </Card>
  );
}
