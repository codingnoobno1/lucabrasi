# Store catalog implementation and rollout

Implemented locally on `codex/store-catalog` in the backend and storefront repositories. No commit, push or Azure rollout was performed. Existing onboarding/Message Studio draft changes were preserved and integrated into verification.

## What is implemented

- Main Admin-only store onboarding, owner selection, publication, delivery coverage and commercial deal assignment at `/admin/stores`. Operations cannot onboard stores or brand partners.
- Two explicit catalog deals: shared platform catalog and partner-owned catalog. Listing approval checks the product's catalog owner against the selected deal. Catalog and stock are not copied when a shared product appears in several stores.
- Immutable deal history and order snapshots of the selling store, deal version and commission. Changing a store deal does not rewrite historical order terms; incompatible active listings must be withdrawn before changing the catalog model.
- Product-type creation in Catalog studio. Categories are shared across stores; products retain one primary product type.
- Public store directory, store pages, store/type/text filters, stock/size/price filtering and SQL pagination. Public listing queries fetch relationships and product media in batches rather than loading the entire catalog into the browser.
- Each store listing has a distinct cart identity. Customers confirm replacing a bag from a different store; the server independently rejects mixed-store checkout and invalid listing/product combinations.
- Checkout validates product/category/listing/store/partner visibility, the submitted size and colour, and the store's delivery PIN rules. Prices remain server-controlled canonical product prices; there are no implicit store price overrides.
- Public product URLs and listing detail respect withdrawal/suspension. Production product-detail errors fail closed rather than substituting seed products.
- Stock compensation records actual deducted units, preventing oversold cancellations from creating stock. Reaccepting paid orders reconciles stock. Dispatch is blocked for tracked orders with unallocated units; operations can retry allocation after replenishment.
- Partner suspension invalidates existing portal sessions and is checked inside order mutations. Staff MFA no longer forces partners to know the staff TOTP secret.
- One database-backed rolling email budget covers OTP, delivery and Message Studio mail across instances, with capacity reserved for authentication. Provider attempts count even if SMTP fails. Placeholder validation also rejects unsupported `{{...}}` syntax.

## API and reverse proxy compatibility

The new endpoints are available under both `/api/v1` and `/api/v2`:

```text
GET /stores?q=...&page=0&size=24
GET /stores/{slug}
GET /catalog/listings?store=...&category=...&q=...&sort=featured&page=0&size=12
GET /catalog/listings/{id}
```

The storefront uses the `/api/v1` aliases so the existing Azure Caddy `/api/v1/*` route works during rollout. The repository Caddyfile also routes `/api/v2/*` for clients that choose v2. Deploy the backend before the new storefront. The old storefront remains compatible with platform products and optional listing IDs.

## Migrations and data integrity

Deploy V9 (the existing Message Studio draft), V10 (stores/listings/ownership/order snapshots/allocation quantities) and V11 (shared mail budget) together with their matching code. Flyway applies them on startup.

V10 creates a platform store for existing products and historical orders. Existing business partners do not automatically become public stores, and old dispatch assignments are not treated as proof of product ownership. Existing orders marked `NOT_TRACKED` retain that legacy inventory policy. For already tracked historical orders, deduction quantities are initialized from the old recorded order state; physical inventory reconciliation is still necessary if legacy records were already inconsistent.

Store ownership is immutable through the admin form. Database uniqueness, foreign keys and allocation bounds supplement application policy checks. Store page DTOs do not expose private partner contacts, commission, internal notes or credentials.

## Deliberate boundaries

- V12 adds a shared **per-variant stock pool**, physical counts, reserved units, optimistic stocktake versions and movement history. Existing unknown totals move to unassigned inventory; Main Admin records actual size/colour counts before those real products become purchasable.
- Unpaid checkout reserves units for 15 minutes. Expiry and cancellation release each hold once; confirmed payments consume it once. Late payments reacquire available stock or enter `RECOVERY_REQUIRED` with dispatch blocked. Gateway initialization runs after the reservation transaction commits, with an initialization claim protecting retries.
- Optional synthetic stores/products are clearly marked, seeded idempotently, and blocked from live checkout. Existing customer, order and payment records are preserved.
- Main Admin and catalog editors manage products. This change does not grant partners unrestricted product editing, price overrides or access to other partners' catalogs.
- Commission is snapshotted for accounting. Gateway funds are not automatically split or redirected to partners, and no partner payout automation was introduced.
- Existing platform courier coverage is preserved for the platform store. Main Admin must enter truthful partner-store coverage; there is no external carrier serviceability integration in this change.

## Verification

- 75 backend tests pass, including the six originally failing audit regressions, store/deal/coverage isolation, inventory retry, dispatched-order protection, MFA scope and concurrent shared mail budgeting. Six browser payment SDK contract tests also pass.
- Frontend lint, TypeScript and production build pass. Two cart boundary tests pass on Node 22+ with type stripping.
- `tools/check-store-catalog.mjs` passed against a real local backend with a disposable H2 database: admin login, partner onboarding, both deal types, product-type creation, product creation, store/type/text search, isolation, pending checkout, mixed-store refusal and desktop/mobile admin layout. Live payment credentials were disabled and no real emails were sent. The script refuses non-loopback origins and a Razorpay-configured backend.
- Browser report/screenshots are in backend `target/store-ui/`. These are disposable test data, not production stores.
- Local database verification used H2 in PostgreSQL compatibility mode. The PostgreSQL CI job now includes migrations, store/inventory isolation and mail-budget concurrency; that expanded CI job has not run yet because the changes have not been pushed.
- Automatic approval review rejected starting the local Next.js storefront server with “blocked by policy.” Therefore frontend pages were built and type/lint tested, and cart logic was tested, but full storefront browser interaction has not been verified in this session.

Before release, run the expanded PostgreSQL CI checks and the storefront browser checks, back up the production database, and deploy the matching backend/storefront images. Because V10 tightens publication and option validation, review existing catalog options and inventory before accepting purchases through the new flow.
