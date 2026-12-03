import { computeTotals } from "./totals";

// Same cases as ProposalModelTest on the backend.
describe("computeTotals", () => {
  it("sums lines and VAT", () => {
    const t = computeTotals([
      { quantity: 1, unitPrice: 80000, vatRate: 27 },
      { quantity: 1, unitPrice: 120000, vatRate: 27 },
      { quantity: 1, unitPrice: 100000, vatRate: 27 },
    ], 50000);
    expect(t).toMatchObject({ subtotal: 300000, net: 250000, vatTotal: 67500, gross: 317500 });
  });

  it("spreads the proposal discount over VAT rates", () => {
    const t = computeTotals([
      { quantity: 2, unitPrice: 50, vatRate: 27, discountPercent: 10 },
      { quantity: 1, unitPrice: 100, vatRate: 0 },
    ], 19);
    expect(t.lines[0]!.net).toBe(90);
    expect(t.net).toBe(171);
    expect(t.vat.find((v) => v.rate === 27)!.base).toBe(81);
    expect(t.vatTotal).toBe(21.87);
    expect(t.gross).toBe(192.87);
  });

  it("caps the discount at the subtotal", () => {
    expect(computeTotals([{ quantity: 1, unitPrice: 100, vatRate: 27 }], 500)).toMatchObject({ net: 0, gross: 0 });
  });
});
