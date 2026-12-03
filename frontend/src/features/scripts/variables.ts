/** Variables a script step may use; values come from the lead, campaign and rep on the calling screen. */
export const SCRIPT_VARIABLES = ["company", "contact", "rep", "offer", "city", "industry"] as const;
export type ScriptVariable = (typeof SCRIPT_VARIABLES)[number];
export type ScriptVars = Partial<Record<ScriptVariable, string | null | undefined>>;

export type Segment = { text: string; variable?: string; missing?: boolean };

/**
 * Splits a step body into plain text and variable segments so React can render them without
 * injecting HTML. Unknown or empty variables stay visible as placeholders.
 */
export function renderScript(body: string, vars: ScriptVars): Segment[] {
  const segments: Segment[] = [];
  const pattern = /\{\{\s*([a-zA-Z]+)\s*\}\}/g;
  let last = 0;
  for (const match of body.matchAll(pattern)) {
    const index = match.index ?? 0;
    if (index > last) segments.push({ text: body.slice(last, index) });
    const name = match[1]!;
    const value = (vars as Record<string, string | null | undefined>)[name];
    segments.push(value ? { text: value, variable: name } : { text: `{{${name}}}`, variable: name, missing: true });
    last = index + match[0].length;
  }
  if (last < body.length) segments.push({ text: body.slice(last) });
  return segments;
}

/** A short, readable step id that does not collide with the existing ones. */
export function newStepId(existing: string[]): string {
  let n = existing.length + 1;
  while (existing.includes(`step${n}`)) n++;
  return `step${n}`;
}
