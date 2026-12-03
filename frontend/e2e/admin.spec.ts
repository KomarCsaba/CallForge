import { expect, test, type Page } from "@playwright/test";
import { PASSWORD, signUp } from "./fixtures";

/** The backend used by the e2e run lists this address in CALLFORGE_PLATFORM_OPERATORS. */
const OPERATOR = "operator@callforge.test";

async function signInOperator(page: Page) {
  await page.goto("/en/login");
  await page.getByLabel("Email").fill(OPERATOR);
  await page.getByLabel("Password").fill(PASSWORD);
  await page.getByRole("button", { name: "Log in" }).click();
  const outcome = await Promise.race([
    page.waitForURL(/\/dashboard$/).then(() => "in" as const),
    page.getByText("Invalid email or password").waitFor().then(() => "no-account" as const),
  ]);
  if (outcome === "in") return;
  // First run against this database: register the operator account.
  await page.goto("/en/signup");
  await page.getByLabel("Full name").fill("Platform Operator");
  await page.getByLabel("Business name").fill("CallForge Ops");
  await page.getByLabel("Email").fill(OPERATOR);
  await page.getByLabel("Password").fill(PASSWORD);
  await page.getByRole("button", { name: "Sign up" }).click();
  await expect(page).toHaveURL(/\/dashboard$/);
}

test("operators suspend a workspace and answer an abuse report", async ({ browser, isMobile }) => {
  test.skip(isMobile, "The operator console is a desktop tool");
  const customerContext = await browser.newContext();
  const customer = await customerContext.newPage();
  const customerEmail = await signUp(customer);

  // The customer reports abuse from inside the app.
  await customer.getByRole("button", { name: "Report a problem" }).first().click();
  const report = customer.getByRole("dialog", { name: "Report a problem" });
  await report.getByLabel("Type").selectOption("ABUSE");
  await report.getByLabel("Subject").fill(`Harassing calls ${customerEmail}`);
  await report.getByLabel("Details").fill("Someone keeps calling from +36 1 234 5678.");
  await report.getByRole("button", { name: "Send" }).click();
  await expect(customer.getByText("Thank you, we received your report.")).toBeVisible();

  const opContext = await browser.newContext();
  const op = await opContext.newPage();
  await signInOperator(op);
  await op.getByRole("link", { name: "Platform admin" }).click();
  await expect(op.getByRole("heading", { name: "Platform administration" })).toBeVisible();
  await expect(op.getByText("System health")).toBeVisible();
  await expect(op.getByText("Healthy").or(op.getByText("Warning")).or(op.getByText("Degraded"))).toBeVisible();

  // Suspend the customer's workspace.
  await op.getByRole("tab", { name: "Workspaces" }).click();
  await op.getByLabel("Search by name or member e-mail").fill(customerEmail);
  await op.getByRole("button", { name: "E2E Kft." }).click();
  const details = op.getByRole("dialog", { name: "E2E Kft." });
  await expect(details.getByText(customerEmail)).toBeVisible();
  await details.getByLabel("Reason for suspension").fill("Terms of service review");
  await details.getByRole("button", { name: "Suspend workspace" }).click();
  await expect(details.getByText("Suspended: Terms of service review")).toBeVisible();

  await customer.goto("/en/leads");
  await expect(customer.getByRole("heading", { name: "E2E Kft. is suspended" })).toBeVisible();

  await details.getByRole("button", { name: "Reactivate" }).click();
  await expect(details.getByRole("button", { name: "Suspend workspace" })).toBeVisible();
  await op.keyboard.press("Escape");
  await customer.reload();
  await expect(customer.getByRole("heading", { name: "Leads" })).toBeVisible();

  // Resolve the abuse report; the customer sees the answer.
  await op.getByRole("tab", { name: "Tickets" }).click();
  await op.getByRole("button", { name: new RegExp(`Harassing calls ${customerEmail}`) }).click();
  const ticket = op.getByRole("dialog");
  await ticket.getByLabel("Status").selectOption("RESOLVED");
  await ticket.getByLabel("Reply to the user").fill("The number has been blocked.");
  await ticket.getByRole("button", { name: "Save" }).click();

  await op.getByRole("tab", { name: "Operator log" }).click();
  await expect(op.getByText("Workspace reactivated").first()).toBeVisible();

  await customer.getByRole("button", { name: "Report a problem" }).first().click();
  await expect(customer.getByText("Reply: The number has been blocked.")).toBeVisible();

  await customerContext.close();
  await opContext.close();
});

test("the operator console is hidden from customers", async ({ page }) => {
  await signUp(page);
  await expect(page.getByRole("link", { name: "Platform admin" })).toHaveCount(0);
  await page.goto("/en/admin");
  await expect(page.getByText("This page is only available to platform operators.")).toBeVisible();
});
