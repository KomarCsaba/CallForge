import { type Page, expect } from "@playwright/test";

export const PASSWORD = "Sup3r-secret-pass";

export function uniqueEmail() {
  return `e2e-${Date.now()}-${Math.random().toString(36).slice(2, 8)}@example.test`;
}

/** Registers a fresh workspace through the UI and lands on the dashboard. */
export async function signUp(page: Page) {
  const email = uniqueEmail();
  await page.goto("/en/signup");
  await page.getByLabel("Full name").fill("E2E Tester");
  await page.getByLabel("Business name").fill("E2E Kft.");
  await page.getByLabel("Email").fill(email);
  await page.getByLabel("Password").fill(PASSWORD);
  await page.getByRole("button", { name: "Sign up" }).click();
  await expect(page).toHaveURL(/\/dashboard$/);
  return email;
}
