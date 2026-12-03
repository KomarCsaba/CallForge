import type { OutcomeView } from "@/api/types";

export function outcomeLabel(outcomes: OutcomeView[], code: string | null | undefined, locale: string): string | null {
  if (!code) return null;
  const o = outcomes.find((x) => x.code === code);
  if (!o) return code;
  return locale === "hu" ? o.labelHu : o.labelEn;
}
