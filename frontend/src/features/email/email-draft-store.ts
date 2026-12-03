import { create } from "zustand";

interface PendingDraft {
  leadId: string;
  subject: string;
  body: string;
}

interface EmailDraftState {
  pending: PendingDraft | null;
  /** Opens the lead's composer pre-filled with this draft (e.g. one the AI assistant wrote). */
  open: (draft: PendingDraft) => void;
  clear: () => void;
}

export const useEmailDraftStore = create<EmailDraftState>()((set) => ({
  pending: null,
  open: (pending) => set({ pending }),
  clear: () => set({ pending: null }),
}));
