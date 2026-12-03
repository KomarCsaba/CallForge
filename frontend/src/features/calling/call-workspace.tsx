"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { ExternalLink, Globe, Headset, MapPin, Mic, MicOff, Phone, PhoneOff, Play, SkipForward, Square } from "lucide-react";
import { useLocale, useTranslations } from "next-intl";
import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { toast } from "sonner";
import { api, ApiError } from "@/api/client";
import type { CallView, CampaignView, NextLead, NextLeadResponse, OutcomeView, QueueStats, SessionView } from "@/api/types";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Field, Input, Textarea } from "@/components/ui/input";
import { EmptyState, Kbd, PageHeader, Skeleton } from "@/components/ui/misc";
import { ObjectionHelper } from "@/features/ai/objection-helper";
import { CallScriptPanel } from "@/features/scripts/call-script-panel";
import { useCampaigns, useCan, useCurrentWorkspace, useMe, useOutcomes } from "@/features/shared/hooks";
import { Link } from "@/i18n/navigation";
import { cn, formatDateTime, formatDuration, formatMoney, toDateTimeLocal } from "@/lib/utils";
import { useCallSessionStore } from "@/stores/call-session";
import { useBrowserCall, useCloudCalling } from "./browser-call";
import { outcomeLabel } from "./outcome-label";

export function CallWorkspace() {
  const sessionId = useCallSessionStore((s) => s.sessionId);
  return sessionId ? <ActiveSession sessionId={sessionId} /> : <CampaignPicker />;
}

// ---------------------------------------------------------------------------------------------
// Campaign picker

function CampaignPicker() {
  const t = useTranslations("call");
  const { data: campaigns, isPending } = useCampaigns();
  const active = campaigns?.filter((c) => c.status === "ACTIVE") ?? [];
  const start = useCallSessionStore((s) => s.start);
  const can = useCan();

  const startSession = useMutation({
    mutationFn: (campaignId: string) =>
      api<SessionView>("/call-sessions", { method: "POST", body: { campaignId } }),
    onSuccess: (s) => start(s.id, s.campaignId, new Date(s.startedAt).getTime()),
    onError: (e) => toast.error((e as Error).message),
  });

  return (
    <div>
      <PageHeader title={t("title")} />
      <p className="mb-4 text-sm text-muted-foreground">{t("chooseCampaign")}</p>
      {isPending ? <Skeleton className="h-32" /> : active.length === 0 ? (
        <Card><EmptyState icon={<PhoneOff />} title={t("noActive")}>
          <Button asChild variant="outline"><Link href="/campaigns">{t("title")}</Link></Button>
        </EmptyState></Card>
      ) : (
        <div className="grid gap-3 sm:grid-cols-2 xl:grid-cols-3">
          {active.map((c) => (
            <CampaignStartCard key={c.id} campaign={c} disabled={!can.makeCalls || startSession.isPending}
                               onStart={() => startSession.mutate(c.id)} />
          ))}
        </div>
      )}
    </div>
  );
}

function CampaignStartCard({ campaign, onStart, disabled }: {
  campaign: CampaignView; onStart: () => void; disabled: boolean;
}) {
  const t = useTranslations("call");
  const tc = useTranslations("campaigns");
  const { data: stats } = useQuery({
    queryKey: ["queue-stats", campaign.id],
    queryFn: () => api<QueueStats>(`/campaigns/${campaign.id}/queue/stats`),
  });
  return (
    <Card className="flex flex-col">
      <CardContent className="flex flex-1 flex-col gap-3">
        <div>
          <p className="font-medium">{campaign.name}</p>
          {campaign.offerName ? <p className="text-sm text-muted-foreground">{campaign.offerName}</p> : null}
        </div>
        <p className="text-sm">
          <span className="text-2xl font-semibold tabular-nums">{stats?.dueNow ?? "–"}</span>{" "}
          <span className="text-muted-foreground">{tc("dueNow")}</span>
        </p>
        <Button className="mt-auto" onClick={onStart} disabled={disabled}><Play /> {t("start")}</Button>
      </CardContent>
    </Card>
  );
}

// ---------------------------------------------------------------------------------------------
// Active session

function useTicker(intervalMs = 1000) {
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    const id = setInterval(() => setNow(Date.now()), intervalMs);
    return () => clearInterval(id);
  }, [intervalMs]);
  return now;
}

function ActiveSession({ sessionId }: { sessionId: string }) {
  const t = useTranslations("call");
  const queryClient = useQueryClient();
  const { campaignId, startedAt, end } = useCallSessionStore();
  const { data: campaigns } = useCampaigns();
  const campaign = campaigns?.find((c) => c.id === campaignId);
  const now = useTicker();

  const session = useQuery({
    queryKey: ["call-session", sessionId],
    queryFn: () => api<SessionView>(`/call-sessions/${sessionId}`),
  });
  const next = useQuery({
    queryKey: ["call-next", sessionId],
    queryFn: () => api<NextLeadResponse>(`/call-sessions/${sessionId}/next`, { method: "POST" }),
    staleTime: Infinity,
    retry: false,
  });

  // The session was ended elsewhere or no longer belongs to us: go back to the picker.
  useEffect(() => {
    const e = next.error ?? session.error;
    if (e instanceof ApiError && [403, 404, 409].includes(e.status)) end();
  }, [next.error, session.error, end]);

  const endSession = useMutation({
    mutationFn: () => api(`/call-sessions/${sessionId}/end`, { method: "POST" }),
    onSettled: () => {
      end();
      queryClient.removeQueries({ queryKey: ["call-next", sessionId] });
    },
  });

  const advance = useCallback(async () => {
    await queryClient.invalidateQueries({ queryKey: ["call-session", sessionId] });
    await queryClient.refetchQueries({ queryKey: ["call-next", sessionId] });
  }, [queryClient, sessionId]);

  const item = next.data?.item;
  const queue = next.data?.queue;

  return (
    <div>
      <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-xl font-semibold tracking-tight">{campaign?.name ?? t("title")}</h1>
          <p className="text-xs text-muted-foreground">{t("shortcuts")}</p>
        </div>
        <div className="flex items-center gap-4 text-sm">
          <Metric label={t("sessionTime")} value={startedAt ? formatDuration((now - startedAt) / 1000) : "–"} />
          <Metric label={t("callsDone")} value={session.data?.completedCalls ?? 0} />
          <Metric label={t("remaining")} value={queue?.dueNow ?? "–"} />
          <Button variant="outline" size="sm" onClick={() => endSession.mutate()} disabled={endSession.isPending}>
            <Square /> {t("end")}
          </Button>
        </div>
      </div>

      {next.isPending ? (
        <div className="grid gap-4 lg:grid-cols-[1fr_380px]"><Skeleton className="h-96" /><Skeleton className="h-96" /></div>
      ) : !item ? (
        <Card><EmptyState icon={<PhoneOff />} title={t("queueEmpty")}>
          <p className="max-w-md text-xs text-muted-foreground">{t("queueEmptyHint")}</p>
          <div className="flex gap-2">
            <Button variant="outline" onClick={() => next.refetch()}>↻</Button>
            <Button onClick={() => endSession.mutate()}>{t("end")}</Button>
          </div>
        </EmptyState></Card>
      ) : (
        <CallCard key={item.queueItemId} sessionId={sessionId} item={item} onDone={advance} />
      )}
    </div>
  );
}

function Metric({ label, value }: { label: string; value: React.ReactNode }) {
  return (
    <div className="text-right">
      <p className="text-[11px] uppercase tracking-wide text-muted-foreground">{label}</p>
      <p className="font-semibold tabular-nums">{value}</p>
    </div>
  );
}

// ---------------------------------------------------------------------------------------------
// The lead being called

function defaultCallback(): string {
  const d = new Date();
  d.setDate(d.getDate() + 1);
  d.setHours(10, 0, 0, 0);
  return toDateTimeLocal(d);
}

function isTyping(target: EventTarget | null) {
  return target instanceof HTMLElement &&
    (target.tagName === "INPUT" || target.tagName === "TEXTAREA" || target.tagName === "SELECT" || target.isContentEditable);
}

function CallCard({ sessionId, item, onDone }: { sessionId: string; item: NextLead; onDone: () => Promise<void> }) {
  const t = useTranslations("call");
  const tl = useTranslations("leads");
  const locale = useLocale();
  const workspace = useCurrentWorkspace();
  const { data: outcomes = [] } = useOutcomes();
  const { activeCall, setActiveCall, campaignId } = useCallSessionStore();
  const { data: me } = useMe();
  const { data: campaigns } = useCampaigns();
  const campaign = campaigns?.find((c) => c.id === campaignId);
  const now = useTicker();
  const lead = item.lead;
  const phone = item.dialPhone;
  const dialRef = useRef<HTMLAnchorElement>(null);
  const cloud = useCloudCalling();
  const browser = useBrowserCall();

  const [outcomeId, setOutcomeId] = useState<string | null>(null);
  const [callNotes, setCallNotes] = useState("");
  const [callbackAt, setCallbackAt] = useState(defaultCallback);
  const [leadNotes, setLeadNotes] = useState(lead.notes ?? "");

  const callForThisItem = activeCall?.queueItemId === item.queueItemId ? activeCall : null;
  const outcome = outcomes.find((o) => o.id === outcomeId);
  const activeOutcomes = useMemo(() => outcomes.filter((o) => o.active), [outcomes]);

  // Lead notes are auto-saved (debounced) so nothing typed during a call is lost.
  useEffect(() => {
    if (leadNotes === (lead.notes ?? "")) return;
    const id = setTimeout(() => {
      api(`/leads/${lead.id}/notes`, { method: "PUT", body: { notes: leadNotes } })
        .catch((e) => toast.error((e as Error).message));
    }, 800);
    return () => clearTimeout(id);
  }, [leadNotes, lead.id, lead.notes]);

  const startCall = useCallback(async (mode: "NATIVE" | "CLOUD" = "NATIVE") => {
    if (callForThisItem) return callForThisItem;
    const call = await api<CallView>("/calls", {
      method: "POST",
      body: { leadId: lead.id, sessionId, queueItemId: item.queueItemId, phone: phone?.e164 ?? phone?.rawValue, mode },
    });
    const started = { callId: call.id, queueItemId: item.queueItemId, startedAt: Date.now(), mode };
    setActiveCall(started);
    return started;
  }, [callForThisItem, lead.id, sessionId, item.queueItemId, phone, setActiveCall]);

  const save = useMutation({
    mutationFn: async () => {
      if (!outcome) throw new Error(t("outcome"));
      if (outcome.requiresCallback && !callbackAt) throw new Error(t("callbackRequired"));
      const call = await startCall();
      if (browser.active) browser.hangUp();
      await api(`/calls/${call.callId}/complete`, {
        method: "POST",
        body: {
          outcomeId: outcome.id,
          notes: callNotes || null,
          durationSeconds: Math.round((Date.now() - call.startedAt) / 1000),
          callbackAt: outcome.requiresCallback ? new Date(callbackAt).toISOString() : null,
        },
      });
      if (leadNotes !== (lead.notes ?? "")) {
        await api(`/leads/${lead.id}/notes`, { method: "PUT", body: { notes: leadNotes } });
      }
    },
    onSuccess: async () => {
      setActiveCall(null);
      toast.success(t("saved"), { duration: 1500 });
      await onDone();
    },
    onError: (e) => toast.error((e as Error).message),
  });

  const skip = useMutation({
    mutationFn: () => api(`/call-sessions/${sessionId}/skip`, { method: "POST", body: { queueItemId: item.queueItemId } }),
    onSuccess: async () => { setActiveCall(null); await onDone(); },
    onError: (e) => toast.error((e as Error).message),
  });

  // Keyboard-first workflow
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if ((e.ctrlKey || e.metaKey) && e.key === "Enter") {
        e.preventDefault();
        if (!save.isPending) save.mutate();
        return;
      }
      if (isTyping(e.target) || e.ctrlKey || e.metaKey || e.altKey) return;
      const key = e.key.toLowerCase();
      if (key === "d" && dialRef.current) { e.preventDefault(); dialRef.current.click(); return; }
      if (key === "b" && canBrowserCall) { e.preventDefault(); onBrowserCall(); return; }
      if (key === "s" && !callForThisItem) { e.preventDefault(); skip.mutate(); return; }
      const match = activeOutcomes.find((o) => o.hotkey === key);
      if (match) { e.preventDefault(); setOutcomeId(match.id); }
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  });

  const onDial = () => {
    startCall().catch((e) => toast.error((e as Error).message));
  };
  // A browser call is placed once per lead visit: a call already started on the phone, or already dialled, is not redialled.
  const canBrowserCall = !!cloud.data?.available && !!phone?.e164 && !phone.suppressed && browser.state === "idle" && !callForThisItem;
  function onBrowserCall() {
    startCall("CLOUD").then((c) => browser.start(c.callId)).catch((e) => toast.error((e as Error).message));
  }

  const contact = lead.contacts.find((c) => c.id === lead.primaryContactId) ?? lead.contacts[0];

  return (
    <div className="grid gap-4 lg:grid-cols-[1fr_380px]">
      <div className="space-y-4">
        <Card>
          <CardContent className="space-y-4 p-5">
            <div className="flex flex-wrap items-start justify-between gap-3">
              <div className="min-w-0">
                <h2 className="truncate text-2xl font-semibold tracking-tight">{lead.company.name}</h2>
                <div className="mt-1 flex flex-wrap items-center gap-x-3 gap-y-1 text-sm text-muted-foreground">
                  {contact ? <span>{contact.fullName}{contact.jobTitle ? ` · ${contact.jobTitle}` : ""}</span> : null}
                  {lead.company.city ? <span className="inline-flex items-center gap-1"><MapPin className="size-3.5" />{lead.company.city}</span> : null}
                  {lead.company.industry ? <span>{lead.company.industry}</span> : null}
                </div>
              </div>
              <div className="flex flex-col items-end gap-1">
                <Badge tone="primary">{t("attempt", { attempt: item.attempts + 1, max: item.maxAttempts })}</Badge>
                {lead.estimatedValue != null && workspace ? (
                  <span className="text-sm tabular-nums text-muted-foreground">
                    {formatMoney(lead.estimatedValue, workspace.currency, locale)}
                  </span>
                ) : null}
              </div>
            </div>

            <div className="flex flex-wrap items-center gap-3">
              {phone ? (
                <a ref={dialRef} href={`tel:${phone.e164 ?? phone.rawValue}`} onClick={onDial}
                   className={cn("inline-flex h-12 items-center gap-2 rounded-md px-5 text-lg font-semibold tabular-nums text-white transition-colors",
                     callForThisItem ? "bg-success" : "bg-primary hover:bg-primary/90")}
                   title={t("dialHint")}>
                  <Phone className="size-5" /> {phone.display}
                  <Kbd>D</Kbd>
                </a>
              ) : (
                <Badge tone="danger">{t("noPhone")}</Badge>
              )}
              {cloud.data?.available && phone ? (
                browser.active ? (
                  <div className="inline-flex items-center gap-2" data-testid="browser-call">
                    <Badge tone={browser.state === "open" ? "success" : "primary"} aria-live="polite">{t(`browser.${browser.state}`)}</Badge>
                    <Button size="sm" variant="outline" onClick={browser.toggleMute} aria-pressed={browser.muted}>
                      {browser.muted ? <MicOff /> : <Mic />} {browser.muted ? t("browser.unmute") : t("browser.mute")}
                    </Button>
                    <Button size="sm" variant="danger" onClick={browser.hangUp}><PhoneOff /> {t("browser.hangUp")}</Button>
                  </div>
                ) : (
                  <Button variant="outline" className="h-12" onClick={onBrowserCall} disabled={!canBrowserCall} title={t("browser.hint")}>
                    <Headset className="size-5" /> {t("browser.call")} <Kbd>B</Kbd>
                  </Button>
                )
              ) : null}
              {browser.state === "ended" || browser.state === "failed" ? (
                <span className={cn("text-sm", browser.state === "failed" ? "text-danger" : "text-muted-foreground")} role="status">
                  {browser.state === "failed" ? t("browser.failed", { error: browser.error ?? "" }) : t("browser.ended")}
                </span>
              ) : null}
              {callForThisItem ? (
                <span className="text-sm text-success" aria-live="polite">
                  {t("callStarted")} · {formatDuration((now - callForThisItem.startedAt) / 1000)}
                </span>
              ) : null}
              {lead.company.website ? (
                <Button asChild variant="outline" size="sm">
                  <a href={lead.company.website} target="_blank" rel="noopener noreferrer"><Globe /> {t("website")} <ExternalLink /></a>
                </Button>
              ) : null}
              <Button asChild variant="ghost" size="sm">
                <Link href={`/leads/${lead.id}`} target="_blank">{tl("details")} <ExternalLink /></Link>
              </Button>
            </div>

            {lead.phones.length > 1 ? (
              <div className="flex flex-wrap gap-2 text-xs">
                {lead.phones.filter((p) => p.id !== phone?.id).map((p) => (
                  <a key={p.id} href={`tel:${p.e164 ?? p.rawValue}`}
                     className={cn("rounded border px-2 py-1 tabular-nums hover:bg-muted", (!p.valid || p.suppressed) && "line-through opacity-60")}>
                    {p.display}{p.label ? ` · ${p.label}` : ""}
                  </a>
                ))}
              </div>
            ) : null}

            <Field label={t("leadNotes")} htmlFor="lead-notes">
              <Textarea id="lead-notes" value={leadNotes} onChange={(e) => setLeadNotes(e.target.value)} rows={4} />
            </Field>
          </CardContent>
        </Card>

        {campaignId ? (
          <CallScriptPanel campaignId={campaignId} leadKey={item.queueItemId} vars={{
            company: lead.company.name, contact: contact?.fullName, rep: me?.user.fullName,
            offer: campaign?.offerName, city: lead.company.city, industry: lead.company.industry,
          }} />
        ) : null}

        <ObjectionHelper leadId={lead.id} campaignId={campaignId} />

        <Card>
          <CardHeader><CardTitle>{t("history")}</CardTitle></CardHeader>
          <CardContent className="p-0">
            {item.history.length === 0 ? (
              <p className="p-4 text-sm text-muted-foreground">{tl("noCalls")}</p>
            ) : (
              <ul className="divide-y text-sm">
                {item.history.map((c) => (
                  <li key={c.id} className="flex flex-wrap items-baseline justify-between gap-2 px-4 py-2.5">
                    <span className="font-medium">{outcomeLabel(outcomes, c.outcomeCode, locale) ?? "—"}</span>
                    <span className="text-xs text-muted-foreground">{formatDateTime(c.startedAt, locale, workspace?.timezone)}</span>
                    {c.notes ? <p className="w-full text-muted-foreground">{c.notes}</p> : null}
                  </li>
                ))}
              </ul>
            )}
          </CardContent>
        </Card>
      </div>

      <Card className="h-fit lg:sticky lg:top-6">
        <CardHeader><CardTitle>{t("outcome")}</CardTitle></CardHeader>
        <CardContent className="space-y-4">
          <div className="grid grid-cols-2 gap-2" role="radiogroup" aria-label={t("outcome")}>
            {activeOutcomes.map((o) => (
              <OutcomeButton key={o.id} outcome={o} locale={locale} selected={o.id === outcomeId}
                             onSelect={() => setOutcomeId(o.id)} />
            ))}
          </div>

          {outcome?.requiresCallback ? (
            <Field label={t("callbackAt")} htmlFor="callback-at">
              <Input id="callback-at" type="datetime-local" value={callbackAt} onChange={(e) => setCallbackAt(e.target.value)} />
              <div className="flex flex-wrap gap-1.5 pt-1">
                {[
                  ["+1h", () => { const d = new Date(); d.setHours(d.getHours() + 1, 0, 0, 0); return d; }],
                  ["+2h", () => { const d = new Date(); d.setHours(d.getHours() + 2, 0, 0, 0); return d; }],
                  ["+1d 10:00", () => { const d = new Date(); d.setDate(d.getDate() + 1); d.setHours(10, 0, 0, 0); return d; }],
                  ["+1w", () => { const d = new Date(); d.setDate(d.getDate() + 7); d.setHours(10, 0, 0, 0); return d; }],
                ].map(([label, make]) => (
                  <Button key={label as string} type="button" variant="secondary" size="sm"
                          onClick={() => setCallbackAt(toDateTimeLocal((make as () => Date)()))}>{label as string}</Button>
                ))}
              </div>
            </Field>
          ) : null}

          <Field label={t("notes")} htmlFor="call-notes">
            <Textarea id="call-notes" value={callNotes} onChange={(e) => setCallNotes(e.target.value)} rows={3} />
          </Field>

          <div className="flex gap-2">
            <Button className="flex-1" size="lg" disabled={!outcome || save.isPending} onClick={() => save.mutate()}>
              {t("saveNext")} <Kbd>Ctrl ↵</Kbd>
            </Button>
            <Button variant="outline" size="lg" disabled={!!callForThisItem || skip.isPending} onClick={() => skip.mutate()}
                    title={t("skip")} aria-label={t("skip")}>
              <SkipForward />
            </Button>
          </div>
        </CardContent>
      </Card>
    </div>
  );
}

function OutcomeButton({ outcome, locale, selected, onSelect }: {
  outcome: OutcomeView; locale: string; selected: boolean; onSelect: () => void;
}) {
  return (
    <button type="button" role="radio" aria-checked={selected} onClick={onSelect}
            className={cn("flex items-center justify-between gap-2 rounded-md border px-2.5 py-2 text-left text-sm transition-colors hover:bg-muted",
              selected && "border-primary bg-primary/10 font-medium",
              outcome.positive && !selected && "border-success/40",
              outcome.suppress && !selected && "border-danger/40")}>
      <span className="leading-tight">{locale === "hu" ? outcome.labelHu : outcome.labelEn}</span>
      {outcome.hotkey ? <Kbd>{outcome.hotkey}</Kbd> : null}
    </button>
  );
}
