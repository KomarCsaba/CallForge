import { newStepId, renderScript } from "./variables";

describe("renderScript", () => {
  it("fills known variables and keeps the rest as placeholders", () => {
    expect(renderScript("Hi {{contact}} from {{ company }}, {{offer}}!", { contact: "Anna", company: "Alfa Kft." })).toEqual([
      { text: "Hi " },
      { text: "Anna", variable: "contact" },
      { text: " from " },
      { text: "Alfa Kft.", variable: "company" },
      { text: ", " },
      { text: "{{offer}}", variable: "offer", missing: true },
      { text: "!" },
    ]);
  });

  it("never interprets markup", () => {
    expect(renderScript("<b>{{company}}</b>", { company: "<script>" })).toEqual([
      { text: "<b>" }, { text: "<script>", variable: "company" }, { text: "</b>" },
    ]);
  });
});

describe("newStepId", () => {
  it("avoids collisions", () => {
    expect(newStepId(["open", "step2"])).toBe("step3");
    expect(newStepId([])).toBe("step1");
  });
});
