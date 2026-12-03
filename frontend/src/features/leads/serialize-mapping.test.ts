import { serializeMapping } from "./import-wizard";

describe("serializeMapping", () => {
  it("drops unmapped fields", () => {
    expect(serializeMapping({ COMPANY_NAME: 0, PHONE: 3, EMAIL: -1 } as never)).toBe("COMPANY_NAME=0,PHONE=3");
  });
});
