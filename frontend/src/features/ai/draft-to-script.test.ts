import { describe, expect, it } from "vitest";
import { draftToScript } from "./script-generator";

const labels = { opening: "Opening", discovery: "Discovery", pitch: "Pitch", close: "Close", next: "Next" };

describe("draftToScript", () => {
  it("builds a linear script from opening to close", () => {
    const script = draftToScript({
      title: "Solar", opening: "Hi {{contact}}", discoveryQuestions: ["How?", "Why?"], pitch: "We help",
      objections: [{ objection: "Too expensive", response: "Let us look at the numbers" }], close: "Demo on Friday?",
    }, labels);
    expect(script.name).toBe("Solar");
    expect(script.content.startStepId).toBe("opening");
    expect(script.content.steps.map((s) => s.id)).toEqual(["opening", "discovery", "pitch", "close"]);
    expect(script.content.steps[1]!.body).toBe("• How?\n• Why?");
    expect(script.content.steps[0]!.responses).toEqual([{ label: "Next", nextStepId: "discovery" }]);
    expect(script.content.steps[3]!.responses).toEqual([]);
  });

  it("keeps step bodies and names within the API limits", () => {
    const script = draftToScript({
      title: "x".repeat(300), opening: "y".repeat(6000), discoveryQuestions: [], pitch: "", objections: [], close: "",
    }, labels);
    expect(script.name).toHaveLength(120);
    expect(script.content.steps[0]!.body).toHaveLength(5000);
  });
});
