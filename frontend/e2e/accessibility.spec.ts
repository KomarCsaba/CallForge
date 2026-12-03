import AxeBuilder from "@axe-core/playwright";
import { expect, test } from "@playwright/test";
import { signUp } from "./fixtures";

async function expectNoSeriousViolations(page: import("@playwright/test").Page) {
  const results = await new AxeBuilder({ page }).withTags(["wcag2a", "wcag2aa"]).analyze();
  const serious = results.violations.filter((v) => v.impact === "serious" || v.impact === "critical");
  expect(serious.map((v) => `${v.id}: ${v.nodes.map((n) => n.target.join(" ")).join(", ")}`)).toEqual([]);
}

test("public pages are accessible", async ({ page }) => {
  for (const path of ["/en/login", "/hu/signup"]) {
    await page.goto(path);
    await expect(page.getByRole("heading").first()).toBeVisible();
    await expectNoSeriousViolations(page);
  }
});

test("app pages are accessible", async ({ page }) => {
  await signUp(page);
  for (const path of ["/en/dashboard", "/en/leads", "/en/campaigns", "/en/pipeline", "/en/proposals", "/en/scripts", "/en/notifications", "/en/automations", "/en/discovery", "/en/admin", "/en/call", "/en/tasks", "/en/settings"]) {
    await page.goto(path);
    await expect(page.getByRole("heading", { level: 1 }).first()).toBeVisible();
    await page.waitForLoadState("networkidle");
    await expectNoSeriousViolations(page);
  }
});
