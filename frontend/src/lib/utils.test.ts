import { formatDuration, relativeChange, toCsv, toDateTimeLocal } from "./utils";

describe("formatDuration", () => {
  it("formats minutes and seconds", () => {
    expect(formatDuration(0)).toBe("0:00");
    expect(formatDuration(65)).toBe("1:05");
  });
  it("adds hours when needed", () => {
    expect(formatDuration(3_725)).toBe("1:02:05");
  });
  it("clamps negatives", () => {
    expect(formatDuration(-10)).toBe("0:00");
  });
});

describe("relativeChange", () => {
  it("returns null without a baseline", () => expect(relativeChange(5, 0)).toBeNull());
  it("computes the ratio", () => expect(relativeChange(15, 10)).toBeCloseTo(0.5));
});

describe("toCsv", () => {
  it("uses semicolons, a BOM and escapes special characters", () => {
    const csv = toCsv([["name", "note"], ["Kovács Kft.", 'say "hi"; bye']]);
    expect(csv.startsWith("﻿")).toBe(true);
    expect(csv.slice(1).split("\r\n")).toEqual(["name;note", 'Kovács Kft.;"say ""hi""; bye"']);
  });
});

describe("toDateTimeLocal", () => {
  it("formats for datetime-local inputs", () => {
    expect(toDateTimeLocal(new Date(2026, 0, 5, 9, 7))).toBe("2026-01-05T09:07");
  });
});
