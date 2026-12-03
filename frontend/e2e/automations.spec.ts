import { expect, test } from "@playwright/test";
import { signUp } from "./fixtures";

test("a manager builds an automation rule from a template and manages it", async ({ page }) => {
  await signUp(page);
  await page.goto("/en/automations");
  await expect(page.getByText("No automation rules yet.")).toBeVisible();

  await page.getByRole("button", { name: /Follow up positive calls/ }).click();
  const dialog = page.getByRole("dialog", { name: "New automation rule" });
  await expect(dialog.getByLabel("Name")).toHaveValue("Follow up positive calls");
  await expect(dialog.getByLabel("Task title 1")).toHaveValue("Follow up with {{company}}");

  // Add a second condition: only for calls that reached a person.
  await dialog.getByRole("button", { name: "Add condition" }).click();
  await dialog.getByLabel("Field 2").selectOption({ label: "Reached a person" });
  await dialog.getByRole("button", { name: "Add action" }).click();
  await dialog.getByLabel("Message 3").fill("Hot lead: {{company}}");
  await dialog.getByRole("button", { name: "Save" }).click();
  await expect(dialog).toBeHidden();

  const rule = page.getByTestId("automation-rule");
  await expect(rule).toContainText("Follow up positive calls");
  await expect(rule).toContainText("Positive outcome is yes and Reached a person is yes");
  await expect(rule).toContainText("Create task, Set lead priority, Send notification");

  const toggle = page.getByLabel("Enabled: Follow up positive calls");
  await expect(toggle).toBeChecked();
  await toggle.click();
  await expect(toggle).not.toBeChecked();
  await expect(rule).toContainText("Disabled");

  await page.getByRole("button", { name: "Edit: Follow up positive calls" }).click();
  await page.getByLabel("Name").fill("Positive calls");
  await page.getByRole("button", { name: "Save" }).click();
  await expect(rule).toContainText("Positive calls");

  page.once("dialog", (d) => d.accept());
  await page.getByRole("button", { name: "Delete: Positive calls" }).click();
  await expect(page.getByText("No automation rules yet.")).toBeVisible();
  await expect(page.getByText("No runs yet.")).toBeVisible();
});
