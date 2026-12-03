import { expect, test } from "@playwright/test";
import { signUp } from "./fixtures";

test("a notification arrives live, without reloading the page", async ({ browser, isMobile }) => {
  const repContext = await browser.newContext();
  const rep = await repContext.newPage();
  const repEmail = await signUp(rep);
  // Wait until the rep's live stream is connected (the bell has loaded).
  const bell = rep.getByRole("button", { name: /^Notifications/ }).locator("visible=true");
  await expect(bell).toHaveAccessibleName("Notifications");

  const ownerContext = await browser.newContext();
  const owner = await ownerContext.newPage();
  const ownerEmail = await signUp(owner);
  await owner.goto("/en/settings");
  await expect(owner.getByRole("cell", { name: ownerEmail })).toBeVisible(); // members loaded, page hydrated
  await owner.getByLabel("Email of a registered user").fill(repEmail);
  await owner.getByRole("button", { name: "Add member" }).click();
  await expect(owner.getByRole("cell", { name: repEmail })).toBeVisible();

  // Pushed over SSE: the unread badge and a toast appear on the rep's open page.
  await expect(bell).toHaveAccessibleName("Notifications, 1 unread", { timeout: 15_000 });
  await expect(rep.getByText(/added you to E2E Kft\. \(Sales rep\)/).first()).toBeVisible();

  await bell.click();
  await rep.getByRole("menuitem", { name: /added you to E2E Kft\./ }).click();
  await expect(bell).toHaveAccessibleName("Notifications");
  if (!isMobile) await expect(rep.getByLabel("Workspace")).toBeVisible(); // now a member of two workspaces

  await repContext.close();
  await ownerContext.close();
});
