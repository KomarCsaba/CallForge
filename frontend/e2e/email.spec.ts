import { expect, test } from "@playwright/test";
import { signUp } from "./fixtures";

// The e2e backend runs with CALLFORGE_EMAIL_DEV_OUTBOX=true: a fake mailbox, nothing leaves the machine.
test("a rep connects a mailbox, uses a template and schedules a follow-up", async ({ page }) => {
  await signUp(page);
  await page.goto("/en/settings");
  const card = page.locator("#email");
  await card.getByRole("button", { name: "Connect Development outbox" }).click();
  await expect(page.locator("[data-sonner-toast]").getByText("Mailbox connected")).toBeVisible();
  await expect(card.getByText("Development outbox")).toBeVisible();

  await card.getByRole("button", { name: "New template" }).click();
  await card.getByLabel("Template name").fill("Intro");
  await card.getByLabel("Subject").fill("Offer for {{company}}");
  await card.getByLabel("Message").fill("Dear {{firstName}},\n\nBest regards,\n{{senderName}}");
  await card.getByRole("button", { name: "Save" }).click();
  await expect(card.getByText("Offer for {{company}}")).toBeVisible();

  await page.goto("/en/leads");
  await page.getByRole("button", { name: "New lead" }).click();
  const leadDialog = page.getByRole("dialog");
  await leadDialog.getByLabel("Company").fill("Levél Kft.");
  await leadDialog.getByLabel("Contact").fill("Anna Smith");
  await leadDialog.getByLabel("Email").fill("anna@level.test");
  await leadDialog.getByRole("button", { name: "Create" }).click();
  await expect(page).toHaveURL(/\/leads\/[0-9a-f-]+$/);

  await page.getByRole("button", { name: "Write" }).click();
  let compose = page.getByRole("dialog", { name: "E-mail to Levél Kft." });
  await compose.getByLabel("Template").selectOption({ label: "Intro" });
  await expect(compose.getByLabel("To")).toHaveValue("anna@level.test");
  await compose.getByRole("button", { name: "Send" }).click();
  await expect(page.getByText("E-mail sent")).toBeVisible();
  const emails = page.getByTestId("lead-email");
  await expect(emails.first()).toContainText("Offer for Levél Kft.");
  await expect(emails.first()).toContainText("Sent");

  await page.getByRole("button", { name: "Write" }).click();
  compose = page.getByRole("dialog", { name: "E-mail to Levél Kft." });
  await compose.getByLabel("Subject").fill("Following up");
  await compose.getByLabel("Message").fill("Any thoughts, {{firstName}}?");
  await compose.getByLabel("Send later (follow-up)").check();
  await compose.getByRole("button", { name: "Schedule" }).click();
  await expect(page.getByText("E-mail scheduled")).toBeVisible();
  const scheduled = emails.filter({ hasText: "Following up" });
  await expect(scheduled).toContainText("Scheduled");
  await scheduled.getByRole("button", { name: "Cancel" }).click();
  await expect(scheduled).toContainText("Cancelled");

  await emails.filter({ hasText: "Offer for" }).getByRole("button").first().click();
  await expect(page.getByRole("dialog").getByText("Dear Anna,")).toBeVisible();
});
