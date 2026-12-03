import { create } from "zustand";
import { createJSONStorage, persist } from "zustand/middleware";

export interface ActiveCall {
  callId: string;
  queueItemId: string;
  startedAt: number;
  /** CLOUD when placed from the browser; such a call is dialled once. */
  mode?: "NATIVE" | "CLOUD";
}

interface CallSessionState {
  sessionId: string | null;
  campaignId: string | null;
  startedAt: number | null;
  activeCall: ActiveCall | null;
  start: (sessionId: string, campaignId: string, startedAt: number) => void;
  setActiveCall: (call: ActiveCall | null) => void;
  end: () => void;
}

/**
 * Calling-screen state. Kept in sessionStorage so an accidental reload resumes the session and the
 * reserved lead instead of losing the rep's place.
 */
export const useCallSessionStore = create<CallSessionState>()(
  persist(
    (set) => ({
      sessionId: null,
      campaignId: null,
      startedAt: null,
      activeCall: null,
      start: (sessionId, campaignId, startedAt) => set({ sessionId, campaignId, startedAt, activeCall: null }),
      setActiveCall: (activeCall) => set({ activeCall }),
      end: () => set({ sessionId: null, campaignId: null, startedAt: null, activeCall: null }),
    }),
    { name: "callforge.call-session", storage: createJSONStorage(() => sessionStorage) },
  ),
);
