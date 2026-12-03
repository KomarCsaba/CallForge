import { expect, test } from "@playwright/test";
import { signUp } from "./fixtures";

test("a rep can create a lead, put it in a campaign and log a call", async ({ page }) => {
  await signUp(page);

  // Lead
  await page.goto("/en/leads");
  await page.getByRole("button", { name: "New lead" }).click();
  const dialog = page.getByRole("dialog");
  await dialog.getByLabel("Company").fill("Playwright Bt.");
  await dialog.getByLabel("Phone").fill("+36 30 123 4567");
  await dialog.getByRole("button", { name: "Create" }).click();
  await expect(page).toHaveURL(/\/leads\/[0-9a-f-]+$/);

  // Campaign, activated, with all NEW leads queued
  await page.goto("/en/campaigns");
  await page.getByRole("button", { name: "New campaign" }).click();
  await page.getByRole("dialog").getByLabel("Campaign name").fill("E2E campaign");
  await page.getByRole("dialog").getByRole("button", { name: "Create" }).click();
  // Follow the link's address: under load a click can navigate while Playwright still retries on the detached link.
  await page.goto((await page.getByRole("link", { name: "E2E campaign" }).getAttribute("href"))!);
  await page.getByRole("button", { name: /Add every lead/ }).click();
  await page.getByRole("button", { name: "Activate" }).click();

  // Calling session
  await page.goto("/en/call");
  await page.getByRole("button", { name: "Start session" }).click();
  await expect(page.getByText("Playwright Bt.")).toBeVisible();
  // Native dialing hands off to the OS dialer, which a headless browser lacks: keep the
  // app's click handler (it registers the call) but stop the tel: navigation itself.
  await page.evaluate(() => document.addEventListener("click", (e) => {
    if ((e.target as Element).closest('a[href^="tel:"]')) e.preventDefault();
  }));
  await page.getByRole("link", { name: /\+36 30 123 4567/ }).click();
  await expect(page.getByText(/Call in progress/)).toBeVisible();
  await page.getByRole("radio", { name: /No answer/ }).click();
  await page.getByRole("button", { name: /Save & next/ }).click();
  await expect(page.getByText("No more callable leads in this campaign.")).toBeVisible();
});
