import { Flame } from "lucide-react";
import { getTranslations } from "next-intl/server";

export default async function AuthLayout({ children }: { children: React.ReactNode }) {
  const t = await getTranslations("auth");
  return (
    <div className="grid min-h-dvh place-items-center px-4 py-10">
      <div className="w-full max-w-sm">
        <div className="mb-8 text-center">
          <div className="inline-flex items-center gap-2 text-lg font-semibold">
            <Flame className="size-6 text-primary" aria-hidden /> CallForge
          </div>
          <p className="mt-1 text-sm text-muted-foreground">{t("tagline")}</p>
        </div>
        {children}
      </div>
    </div>
  );
}
