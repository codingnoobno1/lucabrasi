import assert from "node:assert/strict";
import fs from "node:fs/promises";
import path from "node:path";
import { pathToFileURL } from "node:url";

// Optional local browser checks against MockMvc's exported test fixtures.
const modulePath =
  process.env.PLAYWRIGHT_MODULE ||
  "target/ui-browser/node_modules/playwright/index.mjs";
const { chromium } = await import(pathToFileURL(path.resolve(modulePath)).href);
const browser = await chromium.launch({ channel: "msedge", headless: true });
const context = await browser.newContext();
const page = await context.newPage();
const errors = [];
page.on("pageerror", (error) => errors.push(error.message));
const base = "http://127.0.0.1:8098";
const routes = [
  "/admin/",
  "/admin/orders",
  "/admin/dispatch",
  "/admin/coverage",
  "/admin/brand-partners",
  "/admin/delivery-partners",
  "/admin/customers",
  "/admin/messages",
  "/admin/payments",
  "/admin/reviews",
  "/admin/products",
  "/admin/products/1/edit",
  "/admin/pricing",
  "/admin/refunds",
  "/admin/coupons",
  "/admin/enquiries",
  "/admin/collabs",
  "/admin/settings",
  "/brand-partner",
  "/delivery-partner",
];
const output = path.resolve("target/ui-browser-results");
await fs.mkdir(output, { recursive: true });
const layouts = [];
try {
  for (const width of [1440, 390]) {
    await page.setViewportSize({ width, height: width === 390 ? 844 : 1000 });
    for (const route of routes) {
      const response = await page.goto(base + route);
      assert.equal(response.status(), 200, route);
      await page.locator(".main").waitFor();
      const layout = await page.evaluate(() => ({
        viewport: innerWidth,
        content: document.documentElement.scrollWidth,
        heading: document.querySelector("h1")?.textContent.trim(),
      }));
      layouts.push({ width, route, ...layout });
      assert.ok(
        layout.content <= width + 1,
        `${route} overflows ${width}px: ${layout.content}`,
      );
      if (
        [
          "/admin/",
          "/admin/orders",
          "/admin/dispatch",
          "/admin/reviews",
          "/delivery-partner",
        ].includes(route)
      ) {
        const name = route.replaceAll("/", "-").replace(/^-|-$/g, "");
        await page.screenshot({
          path: path.join(output, `${width}-${name}.png`),
          fullPage: true,
        });
      }
    }
  }
  // Mobile navigation remains accessible and exposes its expanded state.
  await page.goto(base + "/admin/");
  const menu = page.getByRole("button", { name: "Toggle navigation" });
  await menu.click();
  await assert.doesNotReject(() =>
    page
      .getByRole("navigation", { name: "Admin navigation" })
      .waitFor({ state: "visible" }),
  );
  assert.equal(await menu.getAttribute("aria-expanded"), "true");
  await menu.click();
  assert.equal(await menu.getAttribute("aria-expanded"), "false");

  // Client filtering hides unmatched directory records, including on mobile.
  await page.goto(base + "/admin/delivery-partners");
  await page.locator("[data-table-filter]").fill("no-matching-rider-unique");
  assert.equal(
    await page.locator("#partner-directory tbody tr:visible").count(),
    0,
  );
  await page.locator("[data-table-filter]").fill("Preview rider");
  assert.ok(
    (await page.locator("#partner-directory tbody tr:visible").count()) > 0,
  );

  // Structured inputs must retain the existing controller's JSON field contracts.
  await page.goto(base + "/admin/products/1/edit");
  await page.getByLabel("Sizes, separated by commas").fill("8, 9, 9, 10");
  assert.deepEqual(
    JSON.parse(await page.locator("[name=sizesJson]").inputValue()),
    ["8", "9", "10"],
  );
  await page.getByRole("button", { name: "+ Add specification" }).click();
  const specs = page
    .locator("fieldset")
    .filter({ has: page.locator('[data-json-editor="specs"]') });
  await specs.getByLabel("Label", { exact: true }).last().fill("Test label");
  await specs.getByLabel("Value", { exact: true }).last().fill("Test value");
  const rows = JSON.parse(
    await page.locator("[name=specificationsJson]").inputValue(),
  );
  assert.equal(rows.at(-1).label, "Test label");
  assert.equal(rows.at(-1).value, "Test value");
  await specs
    .getByRole("button", { name: /Remove/ })
    .last()
    .click();
  assert.equal(
    JSON.parse(await page.locator("[name=specificationsJson]").inputValue())
      .length,
    rows.length - 1,
  );

  // Inputs in an editable table row belong to that row's form, with CSRF protection.
  for (const [route, prefix] of [
    ["/admin/pricing", "price-"],
    ["/admin/coupons", "coupon-"],
  ]) {
    await page.goto(base + route);
    const forms = await page
      .locator(`form[id^='${prefix}']`)
      .evaluateAll((forms) =>
        forms.map((form) => ({
          id: form.id,
          fields: Array.from(form.elements, (element) => element.name),
          submit: Array.from(form.elements).some(
            (element) => element.type === "submit",
          ),
        })),
      );
    assert.ok(forms.length > 0, route);
    for (const form of forms) {
      assert.ok(form.fields.includes("_csrf"), `${form.id} CSRF token missing`);
      assert.ok(
        form.fields.includes(prefix === "price-" ? "price" : "discountPercent"),
        `${form.id} fields disconnected`,
      );
      assert.equal(form.submit, true, `${form.id} submit disconnected`);
    }
  }

  // Templates fill the preview; the fixture has no mail settings, so sending stays off.
  await page.goto(base + "/admin/messages");
  await page
    .getByRole("button", { name: "Dispatch update", exact: true })
    .click();
  assert.match(
    await page.locator("[data-message-preview]").textContent(),
    /on its way/,
  );
  assert.equal(
    await page
      .getByRole("button", { name: "Email not set up" })
      .isDisabled(),
    true,
  );
  assert.deepEqual(errors, []);
  await fs.writeFile(
    path.join(output, "layout-results.json"),
    JSON.stringify(layouts, null, 2),
  );
  console.log(
    `Passed ${layouts.length} desktop/mobile layout checks and interactive control checks.`,
  );
} finally {
  await browser.close();
}
