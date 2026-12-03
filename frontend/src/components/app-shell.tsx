"use client";

import { useQueryClient } from "@tanstack/react-query";
import { CheckSquare, FileSignature, Flame, KanbanSquare, LayoutDashboard, LogOut, Megaphone, Phone, ScrollText, Settings, ShieldCheck, Telescope, Users, Workflow } from "lucide-react";
import { useLocale, useTranslations } from "next-intl";
import { useCallback, useEffect } from "react";
import { toast } from "sonner";
import { api, ApiError } from "@/api/client";
import type { NotificationView } from "@/api/types";
import { ThemeToggle } from "@/components/theme-toggle";
import { Button } from "@/components/ui/button";
import { Select } from "@/components/ui/input";
import { NotificationBell } from "@/features/notifications/notification-bell";
import { useNotificationText } from "@/features/notifications/notification-text";
import { useLiveEvents } from "@/features/notifications/use-live-events";
import { useFeatures, useMe } from "@/features/shared/hooks";
import { SupportDialog } from "@/features/support/support-dialog";
import { Link, usePathname, useRouter } from "@/i18n/navigation";
import { cn } from "@/lib/utils";
import { useWorkspaceStore } from "@/stores/workspace";

const MOBILE_TABS = ["dashboard", "call", "leads", "pipeline", "tasks"];

/** Nav entries that a platform feature flag can switch off. */
const FEATURE_OF: Record<string, string> = { proposals: "PROPOSALS", automations: "AUTOMATIONS", discovery: "LEAD_DISCOVERY" };

const NAV = [
  { href: "/dashboard", key: "dashboard", icon: LayoutDashboard },
  { href: "/call", key: "call", icon: Phone },
  { href: "/leads", key: "leads", icon: Users },
  { href: "/discovery", key: "discovery", icon: Telescope },
  { href: "/pipeline", key: "pipeline", icon: KanbanSquare },
  { href: "/proposals", key: "proposals", icon: FileSignature },
  { href: "/campaigns", key: "campaigns", icon: Megaphone },
  { href: "/tasks", key: "tasks", icon: CheckSquare },
  { href: "/scripts", key: "scripts", icon: ScrollText },
  { href: "/automations", key: "automations", icon: Workflow },
  { href: "/settings", key: "settings", icon: Settings },
] as const;

export function AppShell({ children }: { children: React.ReactNode }) {
  const t = useTranslations("nav");
  const locale = useLocale();
  const pathname = usePathname();
  const router = useRouter();
  const queryClient = useQueryClient();
  const { data: me, error, isPending } = useMe();
  const { workspaceId, setWorkspaceId } = useWorkspaceStore();

  // Unauthenticated -> login. Unknown or stale workspace -> first workspace of the user.
  useEffect(() => {
    if (error instanceof ApiError && error.status === 401) router.replace("/login");
  }, [error, router]);
  useEffect(() => {
    if (me && !me.workspaces.some((w) => w.id === workspaceId)) {
      setWorkspaceId(me.workspaces[0]?.id ?? null);
    }
  }, [me, workspaceId, setWorkspaceId]);
  // Follow the user's saved interface language.
  useEffect(() => {
    if (me && me.user.locale !== locale) {
      router.replace(pathname, { locale: me.user.locale as "hu" | "en" });
    }
  }, [me, locale, pathname, router]);

  const hasFeature = useFeatures();
  const nav = NAV.filter((n) => !FEATURE_OF[n.key] || hasFeature(FEATURE_OF[n.key]!));
  const notificationText = useNotificationText();
  const onNotification = useCallback((n: NotificationView) => toast(notificationText(n)), [notificationText]);
  useLiveEvents(me ? workspaceId : null, onNotification);

  const logout = async () => {
    await api("/auth/logout", { method: "POST", workspace: false }).catch(() => undefined);
    queryClient.clear();
    router.replace("/login");
  };

  const switchLocale = async (next: "hu" | "en") => {
    if (!me) return;
    await api("/me", { method: "PATCH", workspace: false, body: { fullName: me.user.fullName, locale: next } });
    await queryClient.invalidateQueries({ queryKey: ["me"] });
    router.replace(pathname, { locale: next });
  };

  if (isPending || !me || !workspaceId) {
    return <div className="grid min-h-dvh place-items-center text-sm text-muted-foreground">…</div>;
  }
  const current = me.workspaces.find((w) => w.id === workspaceId);
  const suspended = !!current?.suspendedAt && !pathname.startsWith("/admin");

  return (
    <div className="min-h-dvh md:grid md:grid-cols-[220px_1fr]">
      <aside className="sticky top-0 hidden h-dvh flex-col border-r bg-card/50 md:flex">
        <div className="flex items-center justify-between gap-2 px-4 py-3 font-semibold">
          <span className="flex items-center gap-2"><Flame className="size-5 text-primary" aria-hidden /> CallForge</span>
          <NotificationBell />
        </div>
        {me.workspaces.length > 1 ? (
          <div className="px-3 pb-3">
            <Select aria-label="Workspace" value={workspaceId}
                    onChange={(e) => { setWorkspaceId(e.target.value); queryClient.invalidateQueries(); }}>
              {me.workspaces.map((w) => <option key={w.id} value={w.id}>{w.name}</option>)}
            </Select>
          </div>
        ) : (
          <p className="truncate px-4 pb-3 text-xs text-muted-foreground">{me.workspaces[0]?.name}</p>
        )}
        <nav className="flex flex-1 flex-col gap-0.5 px-2" aria-label="Main">
          {nav.map(({ href, key, icon: Icon }) => {
            const active = pathname === href || pathname.startsWith(`${href}/`);
            return (
              <Link key={href} href={href}
                    className={cn("flex items-center gap-2.5 rounded-md px-2.5 py-1.5 text-sm text-muted-foreground hover:bg-muted hover:text-foreground",
                      active && "bg-muted font-medium text-foreground")}
                    aria-current={active ? "page" : undefined}>
                <Icon className="size-4" aria-hidden /> {t(key)}
              </Link>
            );
          })}
          {me.platformOperator ? (
            <Link href="/admin"
                  className={cn("mt-2 flex items-center gap-2.5 rounded-md border-t px-2.5 py-1.5 pt-2.5 text-sm text-muted-foreground hover:bg-muted hover:text-foreground",
                    pathname.startsWith("/admin") && "bg-muted font-medium text-foreground")}
                  aria-current={pathname.startsWith("/admin") ? "page" : undefined}>
              <ShieldCheck className="size-4" aria-hidden /> {t("admin")}
            </Link>
          ) : null}
        </nav>
        <div className="space-y-2 border-t p-3">
          <p className="truncate text-xs text-muted-foreground" title={me.user.email}>{me.user.fullName}</p>
          <div className="flex items-center gap-1">
            <ThemeToggle />
            <SupportDialog />
            <Button variant="ghost" size="sm" onClick={() => switchLocale(locale === "hu" ? "en" : "hu")}
                    aria-label={t("language")}>
              {locale === "hu" ? "EN" : "HU"}
            </Button>
            <Button variant="ghost" size="icon" onClick={logout} aria-label={t("logout")} title={t("logout")}>
              <LogOut />
            </Button>
          </div>
        </div>
      </aside>

      {/* Mobile: top bar + bottom tab bar */}
      <header className="sticky top-0 z-30 flex items-center justify-between border-b bg-background/90 px-4 py-2 backdrop-blur md:hidden">
        <span className="flex items-center gap-2 font-semibold"><Flame className="size-5 text-primary" aria-hidden /> CallForge</span>
        <div className="flex items-center gap-1">
          <NotificationBell />
          {me.platformOperator ? (
            <Button variant="ghost" size="icon" asChild><Link href="/admin" aria-label={t("admin")}><ShieldCheck /></Link></Button>
          ) : null}
          <ThemeToggle />
          <SupportDialog />
          <Button variant="ghost" size="sm" onClick={() => switchLocale(locale === "hu" ? "en" : "hu")}>
            {locale === "hu" ? "EN" : "HU"}
          </Button>
          <Button variant="ghost" size="icon" onClick={logout} aria-label={t("logout")}><LogOut /></Button>
        </div>
      </header>
      <main className="min-w-0 px-4 pb-24 pt-5 md:px-8 md:pb-10 md:pt-7">
        {suspended ? <SuspendedNotice name={current?.name ?? ""} /> : children}
      </main>
      <nav className="fixed inset-x-0 bottom-0 z-30 grid grid-cols-5 border-t bg-background/95 backdrop-blur md:hidden"
           aria-label="Mobile">
        {nav.filter((n) => MOBILE_TABS.includes(n.key)).map(({ href, key, icon: Icon }) => {
          const active = pathname.startsWith(href);
          return (
            <Link key={href} href={href}
                  className={cn("flex flex-col items-center gap-0.5 py-2 text-[11px] text-muted-foreground",
                    active && "text-primary")}>
              <Icon className="size-5" aria-hidden />{t(key)}
            </Link>
          );
        })}
      </nav>
    </div>
  );
}


function SuspendedNotice({ name }: { name: string }) {
  const t = useTranslations("support");
  return (
    <div className="mx-auto mt-10 max-w-lg space-y-3 rounded-lg border border-warning/50 bg-warning/10 p-6 text-center" role="alert">
      <h1 className="text-lg font-semibold">{t("suspendedTitle", { name })}</h1>
      <p className="text-sm text-muted-foreground">{t("suspendedBody")}</p>
      <SupportDialog label />
    </div>
  );
}
