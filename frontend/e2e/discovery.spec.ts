import { expect, test } from "@playwright/test";
import { signUp } from "./fixtures";

// The e2e backend runs with CALLFORGE_DISCOVERY_DEMO=true: invented businesses, no external directory.
test("a rep finds companies, filters by website segment and imports them as leads", async ({ page }) => {
  await signUp(page);
  await page.goto("/en/discovery");
  await expect(page.getByTestId("quota")).toHaveText("Searches today: 0/50");
  await page.getByLabel("Industry").fill("bakery");
  await page.getByLabel("City").fill("Szeged");
  await page.getByRole("button", { name: "Search" }).click();

  const rows = page.getByTestId("discovery-result");
  await expect(rows).toHaveCount(8);
  await expect(page.getByTestId("quota")).toHaveText("Searches today: 1/50");
  await page.getByRole("button", { name: /^No website/ }).click();
  await expect(rows).toHaveCount(2);
  await expect(rows.first()).toContainText("No website");

  await page.getByRole("button", { name: /^All/ }).click();
  await page.getByLabel("Select all").check();
  await page.getByRole("button", { name: "Import (8)" }).click();
  await expect(page.getByText("8 leads imported, 0 skipped.")).toBeVisible();
  await page.getByRole("button", { name: /^Already leads/ }).click();
  await expect(rows).toHaveCount(8);

  // The history keeps the search; the lead keeps its source.
  await expect(page.getByRole("button", { name: /bakery · Szeged/ })).toBeVisible();
  await rows.first().getByRole("link", { name: "Imported" }).click();
  await expect(page).toHaveURL(/\/leads\/[0-9a-f-]+$/);
  await expect(page.getByRole("heading", { level: 1 })).toContainText("Bakery Szeged");
});
