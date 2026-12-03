import { useWorkspaceStore } from "@/stores/workspace";

/** RFC 9457 problem details returned by the backend. */
export class ApiError extends Error {
  constructor(
    readonly status: number,
    readonly code: string | undefined,
    message: string,
    readonly errors?: Record<string, string>,
  ) {
    super(message);
  }
}

const XSRF_COOKIE = "XSRF-TOKEN";

function readCookie(name: string): string | undefined {
  if (typeof document === "undefined") return undefined;
  return document.cookie
    .split("; ")
    .find((c) => c.startsWith(`${name}=`))
    ?.slice(name.length + 1);
}

async function ensureCsrfCookie(): Promise<string | undefined> {
  let token = readCookie(XSRF_COOKIE);
  if (!token) {
    await fetch("/api/v1/auth/csrf", { credentials: "include" });
    token = readCookie(XSRF_COOKIE);
  }
  return token ? decodeURIComponent(token) : undefined;
}

export interface RequestOptions {
  method?: "GET" | "POST" | "PUT" | "PATCH" | "DELETE";
  body?: unknown;
  form?: FormData;
  query?: Record<string, string | number | boolean | undefined | null>;
  /** Send the X-Workspace-Id header (default true). */
  workspace?: boolean;
  signal?: AbortSignal;
}

export async function api<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const response = await request(path, options, "application/json");
  if (response.status === 204) return undefined as T;
  const text = await response.text();
  return (text ? JSON.parse(text) : undefined) as T;
}

/** Binary download (e.g. a PDF) with the same headers and error handling as {@link api}. */
export async function apiBlob(path: string, options: RequestOptions = {}): Promise<Blob> {
  return (await request(path, options, "*/*")).blob();
}

async function request(path: string, options: RequestOptions, accept: string): Promise<Response> {
  const { method = "GET", body, form, query, workspace = true, signal } = options;
  const headers: Record<string, string> = { Accept: accept };
  if (workspace) {
    const workspaceId = useWorkspaceStore.getState().workspaceId;
    if (workspaceId) headers["X-Workspace-Id"] = workspaceId;
  }
  if (method !== "GET") {
    const token = await ensureCsrfCookie();
    if (token) headers["X-XSRF-TOKEN"] = token;
  }
  if (body !== undefined) headers["Content-Type"] = "application/json";

  const url = new URL(`/api/v1${path}`, window.location.origin);
  for (const [key, value] of Object.entries(query ?? {})) {
    if (value !== undefined && value !== null && value !== "") url.searchParams.set(key, String(value));
  }

  const response = await fetch(url, {
    method,
    headers,
    body: form ?? (body !== undefined ? JSON.stringify(body) : undefined),
    credentials: "include",
    signal,
  });

  if (!response.ok) {
    let problem: { detail?: string; title?: string; code?: string; errors?: Record<string, string> } = {};
    try {
      problem = await response.json();
    } catch {
      // not a problem+json body
    }
    const localized = problem.code ? LOCALIZED[problem.code]?.[pageLanguage()] : undefined;
    throw new ApiError(response.status, problem.code, localized ?? problem.detail ?? problem.title ?? response.statusText,
      problem.errors);
  }
  return response;
}

function pageLanguage(): "hu" | "en" {
  return typeof document !== "undefined" && document.documentElement.lang === "hu" ? "hu" : "en";
}

/** Error codes whose message the user acts on, in the page's language (the server answers in English). */
const LOCALIZED: Record<string, { hu: string; en: string }> = {
  "ai-quota": {
    hu: "Elérted a munkaterület napi AI-keretét. Holnap újra használhatod.",
    en: "Your workspace has used today's AI requests. You can use the assistant again tomorrow.",
  },
  "ai-declined": {
    hu: "Az AI ezt a kérést nem tudta teljesíteni. Fogalmazd át, vagy próbáld más adatokkal.",
    en: "The AI could not help with this request. Rephrase it or try with different data.",
  },
  "ai-unavailable": {
    hu: "Az AI szolgáltatás most nem érhető el. Próbáld újra később.",
    en: "The AI service is not available right now. Please try again later.",
  },
  "ai-not-configured": {
    hu: "Az AI asszisztens nincs beállítva ezen a szerveren.",
    en: "The AI assistant is not configured on this server.",
  },
  "plan-limit-leads": {
    hu: "Elérted a csomagod lead-korlátját. Válts nagyobb csomagra a Beállítások → Előfizetés alatt, vagy archiváld a felesleges leadeket.",
    en: "Your plan's lead limit is reached. Upgrade under Settings → Subscription, or archive leads you no longer need.",
  },
  "plan-limit-seats": {
    hu: "A csomagodban nincs több szabad felhasználói hely. Válts nagyobb csomagra a Beállítások → Előfizetés alatt.",
    en: "Your plan has no free seat. Upgrade under Settings → Subscription.",
  },
  "plan-upgrade-required": {
    hu: "Ez a funkció nem része a csomagodnak. Válts Pro vagy Team csomagra a Beállítások → Előfizetés alatt.",
    en: "This feature is not included in your plan. Upgrade to Pro or Team under Settings → Subscription.",
  },
};
