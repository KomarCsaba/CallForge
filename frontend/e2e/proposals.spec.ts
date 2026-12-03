import AxeBuilder from "@axe-core/playwright";
import { expect, test } from "@playwright/test";
import { signUp } from "./fixtures";

test("a proposal is drafted, sent and accepted by the customer through its public link", async ({ page, browser }) => {
  await signUp(page);
  await page.goto("/en/leads");
  await page.getByRole("button", { name: "New lead" }).click();
  await page.getByRole("dialog").getByLabel("Company").fill("Ajánlat Zrt.");
  await page.getByRole("dialog").getByRole("button", { name: "Create" }).click();
  await expect(page).toHaveURL(/\/leads\/[0-9a-f-]+$/);

  await page.getByRole("button", { name: "Create proposal" }).click();
  await expect(page).toHaveURL(/\/proposals\/[0-9a-f-]+$/);
  await expect(page.getByRole("heading", { name: "Proposal – Ajánlat Zrt." })).toBeVisible();

  await page.getByRole("button", { name: "Add item" }).click();
  const item = page.getByRole("listitem", { name: "Items 1" });
  await item.getByLabel("Item", { exact: true }).fill("Onboarding package");
  await item.getByLabel("Qty").fill("2");
  await item.getByLabel("Unit price").fill("50000");
  await item.getByLabel("VAT %").fill("27");
  // 2 × 50,000 net, 27% VAT → 127,000 gross, computed live.
  await expect(page.getByText("Total", { exact: true }).locator("..")).toContainText("127");

  await page.getByRole("button", { name: "Finalize and send" }).click();
  await expect(page.getByText("Sent", { exact: true }).first()).toBeVisible();
  const link = await page.getByRole("textbox", { name: "Customer link" }).inputValue();
  expect(link).toMatch(/\/en\/p\/[A-Za-z0-9_-]+$/);

  // The customer has no session.
  const customer = await (await browser.newContext()).newPage();
  await customer.goto(link);
  await expect(customer.getByRole("heading", { name: "Proposal – Ajánlat Zrt." })).toBeVisible();
  await expect(customer.getByRole("link", { name: "Download PDF" })).toBeVisible();
  const axe = await new AxeBuilder({ page: customer }).analyze();
  expect(axe.violations).toEqual([]);
  await customer.getByLabel("Your name").fill("Kiss Anna");
  await customer.getByRole("checkbox").check();
  await customer.getByRole("button", { name: "Accept proposal" }).click();
  await expect(customer.getByText("Thank you! Accepted by Kiss Anna.")).toBeVisible();

  await page.reload();
  await expect(page.getByText(/Accepted by Kiss Anna \(version 1\)/)).toBeVisible();
  await expect(page.getByRole("button", { name: "Finalize and send" })).toHaveCount(0);
});
