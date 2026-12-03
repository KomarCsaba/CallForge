"use client";

import { useQuery } from "@tanstack/react-query";
import { useCallback, useEffect, useRef, useState } from "react";
import type { Call, Device } from "@twilio/voice-sdk";
import { api } from "@/api/client";
import { useWorkspaceStore } from "@/stores/workspace";

export interface CloudStatus { available: boolean; callerId?: string | null }
interface VoiceToken { token: string; identity: string; expiresAt: string }

export type BrowserCallState = "idle" | "connecting" | "ringing" | "open" | "ended" | "failed";

export function useCloudCalling() {
  const ws = useWorkspaceStore((s) => s.workspaceId);
  return useQuery({ queryKey: ["cloud-calling", ws], queryFn: () => api<CloudStatus>("/calling/cloud"), enabled: !!ws, staleTime: 5 * 60_000 });
}

const fetchToken = () => api<VoiceToken>("/calling/cloud/token", { method: "POST" }).then((t) => t.token);

/**
 * A call placed from the browser through Twilio. The Voice SDK is loaded on first use; the backend decides
 * what is dialled (the number of the CallForge call whose id is sent), so the browser only names the call.
 */
export function useBrowserCall() {
  const device = useRef<Device | null>(null);
  const call = useRef<Call | null>(null);
  const [state, setState] = useState<BrowserCallState>("idle");
  const [muted, setMuted] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const ensureDevice = useCallback(async () => {
    if (device.current) return device.current;
    const { Device } = await import("@twilio/voice-sdk");
    const d = new Device(await fetchToken(), { closeProtection: true });
    d.on("tokenWillExpire", () => { fetchToken().then((t) => d.updateToken(t)).catch(() => undefined); });
    device.current = d;
    return d;
  }, []);

  const start = useCallback(async (callId: string) => {
    setError(null);
    setMuted(false);
    setState("connecting");
    try {
      const d = await ensureDevice();
      const c = await d.connect({ params: { CallId: callId } });
      call.current = c;
      c.on("ringing", () => setState("ringing"));
      c.on("accept", () => setState("open"));
      c.on("disconnect", () => { setState("ended"); call.current = null; });
      c.on("cancel", () => { setState("ended"); call.current = null; });
      c.on("reject", () => { setState("ended"); call.current = null; });
      c.on("error", (e: { message?: string }) => { setError(e.message ?? "error"); setState("failed"); });
    } catch (e) {
      setError((e as Error).message);
      setState("failed");
    }
  }, [ensureDevice]);

  const hangUp = useCallback(() => { call.current?.disconnect(); }, []);
  const toggleMute = useCallback(() => {
    if (!call.current) return;
    const next = !call.current.isMuted();
    call.current.mute(next);
    setMuted(next);
  }, []);
  const reset = useCallback(() => { setState("idle"); setError(null); }, []);

  useEffect(() => () => {
    call.current?.disconnect();
    device.current?.destroy();
    device.current = null;
  }, []);

  return { state, muted, error, start, hangUp, toggleMute, reset, active: state === "connecting" || state === "ringing" || state === "open" };
}
