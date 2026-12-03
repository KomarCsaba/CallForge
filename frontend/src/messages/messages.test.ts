import en from "./en.json";
import hu from "./hu.json";

function keys(obj: object, prefix = ""): string[] {
  return Object.entries(obj).flatMap(([k, v]) =>
    v && typeof v === "object" ? keys(v as object, `${prefix}${k}.`) : [`${prefix}${k}`]);
}

describe("translations", () => {
  it("hu and en define the same keys", () => {
    expect(keys(hu).sort()).toEqual(keys(en).sort());
  });
});
