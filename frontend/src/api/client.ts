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
    throw new ApiError(response.status, problem.code, problem.detail ?? problem.title ?? response.statusText,
      problem.errors);
  }
  return response;
}
