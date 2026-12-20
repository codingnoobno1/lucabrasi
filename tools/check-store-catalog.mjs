// End-to-end store onboarding against an explicitly local, disposable test database.
import assert from "node:assert/strict";
import fs from "node:fs/promises";
import path from "node:path";
import { pathToFileURL } from "node:url";
const origin = process.env.STORE_TEST_ORIGIN || "http://localhost:18080";
assert.ok(
  ["localhost", "127.0.0.1", "[::1]"].includes(new URL(origin).hostname),
  "This writing test is restricted to a local disposable server.",
);
const modulePath =
  process.env.PLAYWRIGHT_MODULE ||
  "target/ui-browser/node_modules/playwright/index.mjs";
const { chromium } = await import(pathToFileURL(path.resolve(modulePath)).href);
const browser = await chromium.launch({ channel: "msedge", headless: true });
const context = await browser.newContext({
  viewport: { width: 1440, height: 1050 },
});
const page = await context.newPage();
const errors = [];
page.on("pageerror", (error) => errors.push(error.message));
const output = "target/store-ui";
await fs.mkdir(output, { recursive: true });
const suffix = Date.now().toString(36);
async function json(url, options) {
  const response = await fetch(origin + url, options);
  assert.ok(response.ok, `${url}: ${response.status}`);
  return response.json();
}
async function fill(form, values) {
  for (const [name, value] of Object.entries(values))
    await form.locator(`[name="${name}"]`).fill(value);
}
try {
  assert.equal(
    (await json("/api/v1/health")).razorpayConfigured,
    false,
    "Use only a local server without payment credentials",
  );
  await page.goto(origin + "/admin/login");
  await page
    .locator('[name="username"]')
    .fill("admin@lucabrasiinternational.com");
  await page
    .locator('[name="password"]')
    .fill(process.env.STORE_TEST_ADMIN_PASSWORD || "TestAdminPassword123!");
  await Promise.all([
    page.waitForURL(origin + "/admin"),
    page.locator('button[type="submit"]').click(),
  ]);
  await page.goto(origin + "/admin/brand-partners#onboard-partner");
  const partnerForm = page.locator('form[action="/admin/brand-partners/save"]');
  const businessName = "Browser Audit " + suffix;
  await fill(partnerForm, {
    businessName,
    contactName: "Audit Owner",
    email: `store-${suffix}@example.test`,
    phone: "9811000000",
    city: "Yamuna Nagar",
    state: "Haryana",
    pincode: "135001",
    serviceablePincodes: "135*",
    portalPassword: "AuditPartnerPass2026!",
  });
  await Promise.all([
    page.waitForURL(origin + "/admin/brand-partners"),
    partnerForm.locator('button[type="submit"]').click(),
  ]);
  assert.ok(
    (await page.locator("main").innerText()).includes("Saved Brand Partner"),
  );
  const ownedStores = [];
  for (const dealType of ["SHARED_CATALOG", "PARTNER_CATALOG"]) {
    await page.goto(origin + "/admin/stores");
    const form = page.locator('form[action="/admin/stores/save"]');
    await form
      .locator('[name="partnerId"]')
      .selectOption({ label: businessName });
    const slug =
      (dealType === "SHARED_CATALOG" ? "shared-" : "owned-") + suffix;
    await fill(form, {
      name:
        (dealType === "SHARED_CATALOG" ? "Shared Style " : "Partner Denim ") +
        suffix,
      slug,
      description: "A locally tested store catalog.",
      commissionPercent: "10",
      deliveryPincodes: "135*",
    });
    await form.locator('[name="dealType"]').selectOption(dealType);
    await form.locator('[name="status"]').selectOption("ACTIVE");
    await Promise.all([
      page.waitForURL(/\/admin\/stores\?edit=\d+/),
      form.locator('button[type="submit"]').click(),
    ]);
    assert.ok((await page.locator("main").innerText()).includes("Store saved"));
    ownedStores.push({
      id: Number(new URL(page.url()).searchParams.get("edit")),
      slug,
    });
  }
  const [shared, owned] = ownedStores;
  const products = await json("/api/v1/products");
  const shoe = products.find((p) => p.slug === "bravura-oxford-oxblood");
  if (!shoe.variants?.some(variant => variant.size === "9" && variant.colour === "Oxblood" && variant.available > 0)) {
    await page.goto(origin + `/admin/products/${shoe.id}/edit#inventory`);
    const countForm = page.locator(`form[action="/admin/products/${shoe.id}/inventory/count"]`).last();
    await fill(countForm, { sku: `STAGE-SHOE-${suffix}`, onHand: "5", reason: "Disposable staging stock fixture" });
    await countForm.locator('[name="size"]').selectOption("9"); await countForm.locator('[name="colour"]').selectOption("Oxblood");
    await Promise.all([page.waitForURL(/\/edit#inventory$/), countForm.getByRole("button", { name: "Add variant", exact: true }).click()]);
  }
  await page.goto(origin + `/admin/stores?edit=${shared.id}`);
  const listingForm = page
    .locator(`form[action="/admin/stores/${shared.id}/listings"]`)
    .first();
  await listingForm.locator('[name="productId"]').selectOption(String(shoe.id));
  await Promise.all([
    page.waitForURL(origin + `/admin/stores?edit=${shared.id}`),
    listingForm.locator('button[type="submit"]').click(),
  ]);
  assert.equal(
    (
      await json(
        `/api/v1/catalog/listings?store=${shared.slug}&category=leather-shoes`,
      )
    ).total,
    1,
  );
  await page.goto(origin + "/admin/products");
  const categoryForm = page.locator(
    'form[action="/admin/products/categories/create"]',
  );
  await fill(categoryForm, {
    name: "Audit Jeans " + suffix,
    slug: "jeans-" + suffix,
  });
  await Promise.all([
    page.waitForURL(origin + "/admin/products"),
    categoryForm.locator('button[type="submit"]').click(),
  ]);
  const category = (await json("/api/v1/categories")).find(
    (c) => c.slug === "jeans-" + suffix,
  );
  assert.ok(category);
  await page.goto(origin + `/admin/products/new?catalogStoreId=${owned.id}`);
  const productForm = page.locator('form[action="/admin/products/save"]');
  await fill(productForm, {
    skuCode: "AUD-" + suffix,
    name: "Audit Straight Jeans " + suffix,
    slug: "audit-jeans-" + suffix,
    description:
      "Indigo straight-leg jeans, tested through the real product form.",
    mrp: "1999",
    price: "1499",
    stockQuantity: "4",
  });
  await productForm
    .locator('[name="categoryId"]')
    .selectOption(String(category.id));
  await productForm.getByLabel("Sizes, separated by commas").fill("32, 34");
  await productForm.getByLabel("Colour name", { exact: true }).fill("Indigo");
  await productForm.locator('[name="active"]').check();
  await Promise.all([
    page.waitForURL(/\/admin\/products\/\d+\/edit/),
    productForm
      .getByRole("button", { name: "Save product", exact: true })
      .click(),
  ]);
  const editedProductId = Number(new URL(page.url()).pathname.split("/").at(-2));
  const ownCountForm = page.locator(`form[action="/admin/products/${editedProductId}/inventory/count"]`).last();
  await fill(ownCountForm, { sku: `STAGE-DENIM-${suffix}`, onHand: "4", reason: "Disposable staging variant count" });
  await ownCountForm.locator('[name="size"]').selectOption("32");
  await ownCountForm.locator('[name="colour"]').selectOption("Indigo");
  await Promise.all([page.waitForURL(/\/edit#inventory$/), ownCountForm.getByRole("button", { name: "Add variant", exact: true }).click()]);
  const result = await json(
    `/api/v1/catalog/listings?store=${owned.slug}&category=${category.slug}&q=straight%20jeans`,
  );
  assert.equal(result.total, 1);
  const storeTypes = await json(`/api/v1/stores/${owned.slug}/categories`);
  assert.deepEqual(storeTypes.map(type => type.slug), [category.slug]);
  const listing = result.items[0];
  assert.equal(listing.store.id, owned.id);
  assert.equal(listing.product.price, 1499);
  assert.equal(
    (
      await json(
        `/api/v1/catalog/listings?store=${shared.slug}&category=${category.slug}`,
      )
    ).total,
    0,
  );
  assert.equal(
    (await json("/api/v1/catalog/listings?store=no-such-store")).total,
    0,
  );
  const payload = {
    customerName: "Local Browser Buyer",
    customerEmail: "buyer@example.test",
    customerPhone: "9811000000",
    shippingAddress: "1 Test Road",
    city: "Yamuna Nagar",
    state: "Haryana",
    pincode: "135001",
    paymentMethod: "UPI",
    idempotencyKey: crypto.randomUUID(),
    items: [
      {
        productSlug: listing.product.slug,
        size: "32",
        colour: "Indigo",
        quantity: 1,
        listingId: listing.id,
      },
    ],
  };
  const order = await json("/api/v1/orders", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(payload),
  });
  assert.equal(
    order.paymentConfigured,
    false,
    "Local test must not have live payment credentials",
  );
  const sharedListing = (
    await json(`/api/v1/catalog/listings?store=${shared.slug}`)
  ).items[0];
  const mixed = await fetch(origin + "/api/v1/orders", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({
      ...payload,
      idempotencyKey: crypto.randomUUID(),
      items: [
        ...payload.items,
        {
          productSlug: shoe.slug,
          size: "9",
          colour: "Oxblood",
          quantity: 1,
          listingId: sharedListing.id,
        },
      ],
    }),
  });
  assert.equal(mixed.status, 400);
  await page.goto(origin + `/admin/stores?edit=${owned.id}`);
  await page.screenshot({
    path: output + "/stores-admin-desktop.png",
    fullPage: true,
  });
  await page.setViewportSize({ width: 390, height: 844 });
  await page.screenshot({
    path: output + "/stores-admin-mobile.png",
    fullPage: true,
  });
  const horizontalOverflow = await page.evaluate(
    () => document.documentElement.scrollWidth > innerWidth + 2,
  );
  assert.equal(
    horizontalOverflow,
    false,
    "Store onboarding must fit a mobile viewport",
  );
  assert.deepEqual(errors, []);
  const report = {
    passed: true,
    flows: [
      "real admin sign-in",
      "partner onboarding",
      "shared and owned store deals",
      "product type creation",
      "owned product creation",
      "combined store/type/text search",
      "store isolation",
      "pending local checkout",
      "mixed-store rejection",
      "desktop and mobile admin layout",
    ],
    stores: ownedStores,
    screenshots: output,
  };
  await fs.writeFile(output + "/report.json", JSON.stringify(report, null, 2));
  console.log(JSON.stringify(report));
} finally {
  await browser.close();
}
