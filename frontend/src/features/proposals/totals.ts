/**
 * Client-side mirror of ProposalModel.compute (backend) for the live preview while editing.
 * The server recalculates on save; these numbers are never sent back.
 */
export interface ItemInput {
  quantity: number;
  unitPrice: number;
  vatRate: number;
  discountPercent?: number | null;
}

export interface Totals {
  lines: { amount: number; discount: number; net: number }[];
  subtotal: number;
  discount: number;
  net: number;
  vat: { rate: number; base: number; vat: number }[];
  vatTotal: number;
  gross: number;
}

const round2 = (n: number) => Math.round((n + Number.EPSILON) * 100) / 100;

export function computeTotals(items: ItemInput[], discountAmount?: number | null): Totals {
  const lines = items.map((i) => {
    const amount = round2(i.quantity * i.unitPrice);
    const discount = round2((amount * (i.discountPercent ?? 0)) / 100);
    return { amount, discount, net: round2(amount - discount) };
  });
  const subtotal = round2(lines.reduce((s, l) => s + l.net, 0));
  const discount = round2(Math.min(discountAmount ?? 0, subtotal));
  const net = round2(subtotal - discount);
  const base = new Map<number, number>();
  items.forEach((item, idx) => {
    const share = subtotal === 0 ? 0 : (lines[idx]!.net * net) / subtotal;
    base.set(item.vatRate, (base.get(item.vatRate) ?? 0) + share);
  });
  const vat = [...base.entries()].sort(([a], [b]) => a - b)
    .map(([rate, b]) => ({ rate, base: round2(b), vat: round2((b * rate) / 100) }));
  const vatTotal = round2(vat.reduce((s, v) => s + v.vat, 0));
  return { lines, subtotal, discount, net, vat, vatTotal, gross: round2(net + vatTotal) };
}
