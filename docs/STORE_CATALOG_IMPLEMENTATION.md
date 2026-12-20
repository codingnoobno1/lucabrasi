# Store catalog implementation and rollout

Deployed to Azure on 2026-12-20 from `codex/store-catalog` in both repositories. Existing onboarding/Message Studio draft changes were preserved and included. The verified application images are backend `sha-2edc1aaa380c` and storefront `sha-485db4020051`.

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

Deploy V9 (the existing Message Studio draft), V10 (stores/listings/ownership/order snapshots/allocation quantities), V11 (shared mail budget), and V12 (variant inventory and reservations) with their matching code. Flyway applies them on startup. Production migrated from schema 7 to 12.

V10 creates a platform store for existing products and historical orders. Existing business partners do not automatically become public stores, and old dispatch assignments are not treated as proof of product ownership. Existing orders marked `NOT_TRACKED` retain that legacy inventory policy. For already tracked historical orders, deduction quantities are initialized from the old recorded order state; physical inventory reconciliation is still necessary if legacy records were already inconsistent.

Store ownership is immutable through the admin form. Database uniqueness, foreign keys and allocation bounds supplement application policy checks. Store page DTOs do not expose private partner contacts, commission, internal notes or credentials.

## Deliberate boundaries

- V12 adds a shared **per-variant stock pool**, physical counts, reserved units, optimistic stocktake versions and movement history. Existing unknown totals move to unassigned inventory; Main Admin records actual size/colour counts before those real products become purchasable.
- Unpaid checkout reserves units for 15 minutes. Expiry and cancellation release each hold once; confirmed payments consume it once. Late payments reacquire available stock or enter `RECOVERY_REQUIRED` with dispatch blocked. Gateway initialization runs after the reservation transaction commits, with an initialization claim protecting retries.
- Optional synthetic stores/products are clearly marked, seeded idempotently, and blocked from live checkout. Existing customer, order and payment records are preserved.
- Main Admin and catalog editors manage products. This change does not grant partners unrestricted product editing, price overrides or access to other partners' catalogs.
- Commission is snapshotted for accounting. Gateway funds are not automatically split or redirected to partners, and no partner payout automation was introduced.
- Existing platform courier coverage is preserved for the platform store. Main Admin must enter truthful partner-store coverage; there is no external carrier serviceability integration in this change.

## Verification and production rollout

- All 82 backend tests pass against both H2 and PostgreSQL 16.16. Reservation concurrency, expiry, duplicate reconciliation, stale initialization, deal/ownership isolation and mail-budget concurrency are covered. Six payment SDK contracts and two cart boundary tests pass.
- Frontend lint, TypeScript and production build pass. GitHub backend CI/image build [50635540658](https://github.com/codingnoobno1/lucabrasi/actions/runs/50635540658) and frontend image build [50635544138](https://github.com/codingnoobno1/shoes_startup/actions/runs/50635544138) completed successfully.
- Actual immutable Docker images ran against an isolated PostgreSQL database on the existing VM, accessed through loopback SSH tunnels. Admin browser checks covered onboarding both deals, store ownership, inventory counts, checkout and mixed-store refusal. Eleven storefront browser flows passed, including actual timed holds, unavailable variants, store context, cross-store cart protection, demo purchase blocking and mobile layout. SMTP and live gateways were disabled in this staging environment.
- A production backup was restored into an isolated database and migrated through schema 12. A fresh pre-cutover backup, `lucabrasi_20261220T143246Z.dump`, was uploaded and verified in Azure Blob daily and weekly storage. Production checks preserved both orders, their aggregate total and all 169 original stock units.
- Production release was marked healthy at `2026-12-20T14:33:37Z`. Read-only live desktop/mobile browser checks passed with four public stores and fourteen listings (five existing products and nine labelled synthetic products). Checkout maintenance was then removed; an empty order request returned validation status 400. All four production containers and readiness checks passed again after staging cleanup.
- No real payments or emails were sent during validation. Live gateway charging, actual SMTP delivery and production load capacity were not tested by this release.

## Operating the release

1. The initial rollout preserved 169 units as unassigned. At the owner's subsequent request, those units were randomly allocated across 70 size/colour combinations for Azure buying tests, with an auditable stocktake and every product total preserved. These synthetic counts enable purchases for testing; Main Admin must replace them with physical counts before fulfilment. See `docs/CUSTOMER_ACCOUNTS_RELEASE.md`.
2. Optional synthetic catalog data is enabled with `APP_DEMO_CATALOG_ENABLED=true`. It creates clearly labelled sample stores/products and never creates customers, credentials, real orders or payments. Synthetic products cannot be bought. Existing customer data was preserved.
3. New deployments and rollback run `check-inventory-compatibility.sh` before changing image tags. Once schema 12 exists, an old backend without variant reservation support is refused. Recover using a compatible application release; do not automatically restore the database and discard newer payments/orders.
4. `checkout-maintenance.sh on|off` changes only the explicit checkout routes. It verifies that the running proxy reads the host configuration, validates and reloads Caddy. If an earlier file replacement left a stale bind mount, recreate only Caddy using the production compose/env files, retry, and prove an empty order request returns 503 before migration. After release checks, switch maintenance off and prove the request returns 400.
5. Application image tags refer to the tested source commits. Follow-up commits containing operations scripts, test harnesses and this report do not change the running application images. Both repositories remain on the pushed `codex/store-catalog` branches.

No new paid Azure resources were provisioned. Temporary staging containers, their in-memory database, network and SSH tunnels were removed after successful deployment. Evidence is retained locally under backend `target/store-ui/`, `target/inventory-storefront/` and `target/inventory-live/`.
