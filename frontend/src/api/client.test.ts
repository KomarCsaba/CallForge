import { useWorkspaceStore } from "@/stores/workspace";
import { api, ApiError } from "./client";

const json = (status: number, body: unknown) =>
  new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json" } });

describe("api client", () => {
  beforeEach(() => {
    useWorkspaceStore.setState({ workspaceId: "ws-1" });
    document.cookie = "XSRF-TOKEN=tok%3D1";
  });
  afterEach(() => vi.restoreAllMocks());

  it("sends the workspace header, query and CSRF token", async () => {
    const fetchMock = vi.spyOn(globalThis, "fetch").mockResolvedValue(json(200, { ok: true }));
    await api("/leads", { method: "POST", body: { a: 1 }, query: { page: 2, q: "" } });
    const [url, init] = fetchMock.mock.calls[0]!;
    expect(String(url)).toMatch(/\/api\/v1\/leads\?page=2$/);
    const headers = init!.headers as Record<string, string>;
    expect(headers["X-Workspace-Id"]).toBe("ws-1");
    expect(headers["X-XSRF-TOKEN"]).toBe("tok=1");
    expect(init!.body).toBe('{"a":1}');
  });

  it("omits the workspace header when asked", async () => {
    const fetchMock = vi.spyOn(globalThis, "fetch").mockResolvedValue(json(200, {}));
    await api("/me", { workspace: false });
    expect((fetchMock.mock.calls[0]![1]!.headers as Record<string, string>)["X-Workspace-Id"]).toBeUndefined();
  });

  it("maps problem details to ApiError", async () => {
    vi.spyOn(globalThis, "fetch").mockResolvedValue(json(409, { detail: "Locked", code: "LEAD_LOCKED" }));
    const error = await api("/calls", { method: "POST", body: {} }).catch((e: unknown) => e);
    expect(error).toBeInstanceOf(ApiError);
    expect(error).toMatchObject({ status: 409, code: "LEAD_LOCKED", message: "Locked" });
  });
});
