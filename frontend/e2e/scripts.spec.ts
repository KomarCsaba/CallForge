import { expect, test } from "@playwright/test";
import { signUp } from "./fixtures";

test("a campaign script guides the call and edits create new versions", async ({ page }) => {
  await signUp(page);

  await page.goto("/en/leads");
  await page.getByRole("button", { name: "New lead" }).click();
  await page.getByRole("dialog").getByLabel("Company").fill("Script Bt.");
  await page.getByRole("dialog").getByLabel("Phone").fill("+36 30 765 4321");
  await page.getByRole("dialog").getByRole("button", { name: "Create" }).click();
  await expect(page).toHaveURL(/\/leads\/[0-9a-f-]+$/);

  await page.goto("/en/campaigns");
  await page.getByRole("button", { name: "New campaign" }).click();
  await page.getByRole("dialog").getByLabel("Campaign name").fill("Script campaign");
  await page.getByRole("dialog").getByRole("button", { name: "Create" }).click();
  // Follow the link's address: under load a click can navigate while Playwright still retries on the detached link.
  await page.goto((await page.getByRole("link", { name: "Script campaign" }).getAttribute("href"))!);
  await page.getByLabel("Call script").selectOption({ label: "Basic cold call (v1)" });
  await expect(page.getByRole("link", { name: "Script →" })).toBeVisible();
  await page.getByRole("button", { name: /Add every lead/ }).click();
  await page.getByRole("button", { name: "Activate" }).click();

  await page.goto("/en/call");
  await page.getByRole("button", { name: "Start session" }).click();
  const panel = page.locator("mark", { hasText: "Script Bt." });
  await expect(panel).toBeVisible();
  await page.getByRole("button", { name: "Yes, go ahead" }).click();
  await expect(page.getByText(/Step 2 · Discovery/)).toBeVisible();
  await page.getByRole("tab", { name: "Objection handling" }).click();
  await page.getByLabel("Search objections…").fill("expensive");
  await expect(page.getByText("It's too expensive.")).toBeVisible();

  await page.getByRole("button", { name: "End session" }).click();
  await page.goto("/en/scripts");
  await page.getByRole("link", { name: /Basic cold call/ }).click();
  await page.getByLabel("Step title").first().fill("Greeting");
  await page.getByLabel("What changed? (optional)").fill("Renamed the first step");
  await page.getByRole("button", { name: "Save as new version" }).click();
  await expect(page.getByText("v2", { exact: true }).first()).toBeVisible();
  await expect(page.getByText("Renamed the first step")).toBeVisible();
});
