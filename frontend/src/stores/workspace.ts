import { create } from "zustand";
import { persist } from "zustand/middleware";

interface WorkspaceState {
  workspaceId: string | null;
  setWorkspaceId: (id: string | null) => void;
}

/** The workspace the user is working in; sent as X-Workspace-Id with every request. */
export const useWorkspaceStore = create<WorkspaceState>()(
  persist(
    (set) => ({
      workspaceId: null,
      setWorkspaceId: (workspaceId) => set({ workspaceId }),
    }),
    { name: "callforge.workspace" },
  ),
);
