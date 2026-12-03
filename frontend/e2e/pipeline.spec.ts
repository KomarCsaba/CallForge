import { expect, test } from "@playwright/test";
import { signUp } from "./fixtures";

test("a deal can be created from a lead and dragged to Won", async ({ page, isMobile }) => {
  await signUp(page);
  await page.goto("/en/leads");
  await page.getByRole("button", { name: "New lead" }).click();
  await page.getByRole("dialog").getByLabel("Company").fill("Kanban Kft.");
  await page.getByRole("dialog").getByRole("button", { name: "Create" }).click();
  await expect(page).toHaveURL(/\/leads\/[0-9a-f-]+$/);

  await page.getByRole("button", { name: "New deal" }).click();
  const dialog = page.getByRole("dialog");
  await dialog.getByLabel("Value").fill("300000");
  await dialog.getByRole("button", { name: "Create" }).click();
  await expect(page.getByRole("button", { name: /Kanban Kft\./ }).filter({ hasText: "Interested" })).toBeVisible();

  // Wide enough for every stage column to be on screen while dragging.
  if (!isMobile) await page.setViewportSize({ width: 1680, height: 900 });
  await page.goto("/en/pipeline");
  const card = page.getByRole("article").filter({ hasText: "Kanban Kft." });
  await expect(card).toBeVisible();
  const won = page.getByRole("region", { name: "Won" });

  if (isMobile) {
    await card.getByRole("combobox").selectOption({ label: "Won" });
  } else {
    const handle = card.getByRole("button", { name: /Move:/ });
    const from = (await handle.boundingBox())!;
    const to = (await won.boundingBox())!;
    await page.mouse.move(from.x + from.width / 2, from.y + from.height / 2);
    await page.mouse.down();
    await page.mouse.move(from.x + 20, from.y + 20, { steps: 5 });
    await page.mouse.move(to.x + to.width / 2, to.y + 60, { steps: 15 });
    await page.mouse.up();
  }
  await expect(won.getByRole("article").filter({ hasText: "Kanban Kft." })).toBeVisible();
  await expect(page.getByText("Won (30 days)").locator("..")).toContainText("300");

  await page.reload();
  await expect(page.getByRole("region", { name: "Won" }).getByRole("link", { name: "Kanban Kft." })).toBeVisible();
});
