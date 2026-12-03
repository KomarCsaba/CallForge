import { expect, test } from "@playwright/test";
import { signUp } from "./fixtures";

// The e2e backend runs with CALLFORGE_AI_DEV=true: canned answers, no model is called.
test("a rep gets AI suggestions for a lead and drafts a call script", async ({ page }) => {
  await signUp(page);
  await page.goto("/en/leads");
  await page.getByRole("button", { name: "New lead" }).click();
  const leadDialog = page.getByRole("dialog");
  await leadDialog.getByLabel("Company").fill("Napfény Kft.");
  await leadDialog.getByLabel("Contact").fill("Anna Kiss");
  await leadDialog.getByRole("button", { name: "Create" }).click();
  await expect(page).toHaveURL(/\/leads\/[0-9a-f-]+$/);

  const card = page.getByTestId("ai-card");
  const result = card.getByTestId("ai-result");
  await card.getByRole("button", { name: "Score" }).click();
  await expect(result).toContainText("72");
  await expect(result).toContainText("Warm");
  await expect(result).toContainText("[dev] Call back and propose a demo");

  await card.getByRole("button", { name: "Company brief" }).click();
  await expect(result).toContainText("Talking points");

  await card.getByRole("button", { name: "E-mail draft" }).click();
  await card.getByLabel("Goal of the e-mail").fill("Book a demo");
  await card.getByRole("button", { name: "Generate" }).click();
  await expect(result).toContainText("[dev] Follow-up on our call");
  await result.getByRole("button", { name: "Open in composer" }).click();
  await expect(page.getByRole("dialog", { name: "E-mail to Napfény Kft." })).toBeVisible();
  await page.keyboard.press("Escape");

  await page.goto("/en/scripts");
  await page.getByRole("button", { name: "Generate script with AI" }).click();
  const dialog = page.getByRole("dialog", { name: "Generate script with AI" });
  await dialog.getByLabel("Offer / product").fill("Solar panel leasing");
  await dialog.getByRole("button", { name: "Generate" }).click();
  await expect(dialog.getByTestId("ai-script-draft")).toContainText("[dev] Cold call script");
  await dialog.getByRole("button", { name: "Create script" }).click();
  await expect(page).toHaveURL(/\/scripts\/[0-9a-f-]+$/);
  await expect(page.getByText("[dev] Hello {{contact}}", { exact: false }).first()).toBeVisible();
});
