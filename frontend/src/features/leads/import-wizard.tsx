"use client";

import { useMutation } from "@tanstack/react-query";
import { CheckCircle2, Copy, Download, FileUp, XCircle } from "lucide-react";
import { useTranslations } from "next-intl";
import { useState } from "react";
import { toast } from "sonner";
import { api } from "@/api/client";
import type { ImportField, ImportPreview, ImportResult } from "@/api/types";
import { IMPORT_FIELDS } from "@/api/types";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Field, Input, Label, Select, Textarea } from "@/components/ui/input";
import { PageHeader, StatCard } from "@/components/ui/misc";
import { useCampaigns } from "@/features/shared/hooks";
import { Link } from "@/i18n/navigation";
import { cn, toCsv } from "@/lib/utils";

type Mapping = Partial<Record<ImportField, number>>;

/** Serializes the mapping in the backend's "FIELD=index,FIELD=index" format. */
export function serializeMapping(mapping: Mapping): string {
  return Object.entries(mapping)
    .filter(([, index]) => index !== undefined && index >= 0)
    .map(([field, index]) => `${field}=${index}`)
    .join(",");
}

export function ImportWizard() {
  const t = useTranslations("import");
  const tc = useTranslations("common");
  const { data: campaigns = [] } = useCampaigns();
  const [step, setStep] = useState<1 | 2 | 3>(1);
  const [file, setFile] = useState<File | null>(null);
  const [pasted, setPasted] = useState("");
  const [preview, setPreview] = useState<ImportPreview | null>(null);
  const [mapping, setMapping] = useState<Mapping>({});
  const [campaignId, setCampaignId] = useState("");
  const [requirePhone, setRequirePhone] = useState(true);
  const [source, setSource] = useState("");
  const [result, setResult] = useState<ImportResult | null>(null);

  const payload = () => {
    const form = new FormData();
    if (file) form.append("file", file);
    else form.append("pasted", new Blob([pasted], { type: "text/plain" }));
    return form;
  };

  const analyze = useMutation({
    mutationFn: () => api<ImportPreview>("/leads/import/preview", { method: "POST", form: payload() }),
    onSuccess: (p) => {
      setPreview(p);
      setMapping(p.suggestedMapping as Mapping);
      setSource(file?.name ?? "");
      setStep(2);
    },
    onError: (e) => toast.error((e as Error).message),
  });

  const run = useMutation({
    mutationFn: () => {
      const form = payload();
      form.append("mapping", new Blob([serializeMapping(mapping)], { type: "text/plain" }));
      form.append("requirePhone", new Blob([String(requirePhone)], { type: "text/plain" }));
      if (campaignId) form.append("campaignId", new Blob([campaignId], { type: "text/plain" }));
      if (source.trim()) form.append("source", new Blob([source.trim()], { type: "text/plain" }));
      return api<ImportResult>("/leads/import", { method: "POST", form });
    },
    onSuccess: (r) => { setResult(r); setStep(3); },
    onError: (e) => toast.error((e as Error).message),
  });

  const downloadErrors = () => {
    if (!result) return;
    const csv = toCsv([[t("row"), t("reason")], ...result.errors.map((e) => [e.row, e.reason])]);
    const url = URL.createObjectURL(new Blob([csv], { type: "text/csv;charset=utf-8" }));
    const a = document.createElement("a");
    a.href = url;
    a.download = "import-errors.csv";
    a.click();
    URL.revokeObjectURL(url);
  };

  const reset = () => {
    setStep(1); setFile(null); setPasted(""); setPreview(null); setMapping({}); setResult(null);
  };

  const columnFor = (index: number) =>
    (Object.entries(mapping).find(([, i]) => i === index)?.[0] ?? "") as ImportField | "";

  const assign = (index: number, field: ImportField | "") => {
    const next: Mapping = {};
    for (const [f, i] of Object.entries(mapping) as [ImportField, number][]) {
      if (i !== index && f !== field) next[f] = i;
    }
    if (field) next[field] = index;
    setMapping(next);
  };

  return (
    <div className="mx-auto max-w-5xl">
      <PageHeader title={t("title")} />
      <ol className="mb-5 flex gap-2 text-sm" aria-label="Steps">
        {[t("step1"), t("step2"), t("step3")].map((label, i) => (
          <li key={label} className={cn("flex items-center gap-2 rounded-full border px-3 py-1",
            step === i + 1 ? "border-primary bg-primary/10 font-medium" : "text-muted-foreground")}
              aria-current={step === i + 1 ? "step" : undefined}>
            <span className="tabular-nums">{i + 1}</span> {label}
          </li>
        ))}
      </ol>

      {step === 1 ? (
        <Card>
          <CardContent className="space-y-5">
            <label className="flex cursor-pointer flex-col items-center justify-center gap-2 rounded-lg border-2 border-dashed px-6 py-10 text-center hover:bg-muted/40">
              <FileUp className="size-8 text-muted-foreground" />
              <span className="font-medium">{file ? file.name : t("upload")}</span>
              <span className="text-xs text-muted-foreground">{t("uploadHint")}</span>
              <input type="file" className="sr-only" accept=".csv,.tsv,.txt,.xlsx"
                     onChange={(e) => { setFile(e.target.files?.[0] ?? null); setPasted(""); }} />
            </label>
            <p className="text-center text-xs uppercase tracking-wide text-muted-foreground">{t("or")}</p>
            <Field label={t("paste")} htmlFor="pasted" hint={t("pasteHint")}>
              <Textarea id="pasted" rows={6} className="font-mono text-xs" value={pasted}
                        onChange={(e) => { setPasted(e.target.value); setFile(null); }} />
            </Field>
            <div className="flex justify-end">
              <Button disabled={(!file && !pasted.trim()) || analyze.isPending} onClick={() => analyze.mutate()}>
                <Copy /> {t("analyze")}
              </Button>
            </div>
          </CardContent>
        </Card>
      ) : null}

      {step === 2 && preview ? (
        <div className="space-y-4">
          <Card>
            <CardHeader>
              <CardTitle>{t("mapping")}</CardTitle>
              <span className="text-xs text-muted-foreground">{t("rows", { count: preview.totalRows })}</span>
            </CardHeader>
            <CardContent className="overflow-x-auto p-0">
              <table className="w-full text-sm">
                <thead>
                  <tr className="border-b bg-muted/40">
                    {preview.headers.map((h, i) => (
                      <th key={i} className="min-w-40 px-3 py-2 text-left align-top">
                        <p className="mb-1.5 truncate text-xs font-medium text-muted-foreground">{h || `#${i + 1}`}</p>
                        <Select aria-label={`${h} →`} value={columnFor(i)} className="h-8"
                                onChange={(e) => assign(i, e.target.value as ImportField | "")}>
                          <option value="">{t("notImported")}</option>
                          {IMPORT_FIELDS.map((f) => <option key={f} value={f}>{t(`fields.${f}`)}</option>)}
                        </Select>
                      </th>
                    ))}
                  </tr>
                </thead>
                <tbody>
                  {preview.sample.map((row, r) => (
                    <tr key={r} className="border-b last:border-0">
                      {preview.headers.map((_, c) => (
                        <td key={c} className={cn("max-w-56 truncate px-3 py-1.5", columnFor(c) === "" && "text-muted-foreground/60")}>
                          {row[c] ?? ""}
                        </td>
                      ))}
                    </tr>
                  ))}
                </tbody>
              </table>
            </CardContent>
          </Card>
          <Card>
            <CardContent className="grid gap-4 sm:grid-cols-3">
              <Field label={t("campaign")} htmlFor="campaign">
                <Select id="campaign" value={campaignId} onChange={(e) => setCampaignId(e.target.value)}>
                  <option value="">{t("noCampaign")}</option>
                  {campaigns.filter((c) => c.status !== "COMPLETED").map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
                </Select>
              </Field>
              <Field label={t("source")} htmlFor="source">
                <Input id="source" value={source} onChange={(e) => setSource(e.target.value)} />
              </Field>
              <div className="flex items-end pb-2">
                <Label className="flex items-center gap-2 font-normal">
                  <input type="checkbox" checked={requirePhone} onChange={(e) => setRequirePhone(e.target.checked)} />
                  {t("requirePhone")}
                </Label>
              </div>
            </CardContent>
          </Card>
          <div className="flex justify-between">
            <Button variant="ghost" onClick={() => setStep(1)}>{tc("back")}</Button>
            <Button disabled={mapping.COMPANY_NAME === undefined || run.isPending} onClick={() => run.mutate()}>
              {run.isPending ? tc("loading") : t("run")}
            </Button>
          </div>
        </div>
      ) : null}

      {step === 3 && result ? (
        <div className="space-y-4">
          <div className="grid gap-3 sm:grid-cols-3">
            <StatCard label={t("valid")} value={<span className="inline-flex items-center gap-2 text-success"><CheckCircle2 className="size-5" />{result.created}</span>} />
            <StatCard label={t("duplicates")} value={result.duplicates} />
            <StatCard label={t("invalidRows")} value={<span className={result.invalid ? "text-danger" : ""}>{result.invalid}</span>} />
          </div>
          {result.errors.length > 0 ? (
            <Card>
              <CardHeader>
                <CardTitle className="flex items-center gap-2"><XCircle className="size-4 text-danger" /> {result.errors.length}</CardTitle>
                <Button variant="outline" size="sm" onClick={downloadErrors}><Download /> {t("errorReport")}</Button>
              </CardHeader>
              <CardContent className="max-h-72 overflow-y-auto p-0">
                <table className="w-full text-sm">
                  <tbody>
                    {result.errors.slice(0, 200).map((e) => (
                      <tr key={e.row} className="border-b last:border-0">
                        <td className="w-20 px-3 py-1.5 tabular-nums text-muted-foreground">{e.row}</td>
                        <td className="px-3 py-1.5">{e.reason}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </CardContent>
            </Card>
          ) : null}
          <div className="flex justify-end gap-2">
            <Button variant="outline" onClick={reset}>{t("again")}</Button>
            <Button asChild><Link href="/leads">{t("toLeads")}</Link></Button>
          </div>
        </div>
      ) : null}
    </div>
  );
}
