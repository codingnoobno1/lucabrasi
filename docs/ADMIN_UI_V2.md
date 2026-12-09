# Admin UI v2

The existing Java 21 / Spring Boot / Thymeleaf application now uses a shared light interface with a navy sidebar, grouped navigation, responsive tables and mobile partner workflows. It adds no runtime service, frontend framework, paid component or database migration.

## Workspaces

| Area | Working behavior |
| --- | --- |
| Overview | Recorded revenue, attention queues, fulfillment stage counts, recent orders and low stock. Counts cover all recorded activity. |
| Orders | Server-side search, payment and fulfillment filters, 25-row pagination, acceptance and order details. Courier updates cannot set payment status. |
| Dispatch | Searchable queues and assignment controls filtered by stored PIN coverage and approved/active partner status. Existing assignments outside current coverage remain visible. |
| Network | Partner and rider directories, directory filtering, onboarding and links to enquiries and collaborations. PIN lookup uses existing coverage rules. |
| Customer contacts | Paginated order contacts with phone/email links. Repeat customers can appear on several orders; this is not a deduplicated CRM or a marketing consent register. |
| Catalog | Structured size, colour and specification controls, media uploads, product search, pricing and coupon forms with correct HTML form associations. Invalid or unexpected JSON remains editable without silently discarding data. |
| Payments | Paginated recorded payment states, provider references and links to refund records, policies and dealer coupons. |
| Reviews | Server-side search and visibility filtering, verified-purchase labels, publication controls and confirmed permanent deletion. |
| Partner portals | Hub order actions, coverage and estimated commissions; mobile delivery cards with calling, delivery progress, customer code and cash collection fields. |
| Message studio | Local text template preview only. No message is sent or saved. |

The new staff workspaces require ADMIN or OPERATIONS. Catalog editing remains limited to ADMIN or CATALOG_EDITOR, settings to ADMIN, and partners retain their separate portal roles. Existing CSRF protection and secured mutation endpoints are retained.

## Integration boundaries

Email, SMS and WhatsApp sending still need provider integration and delivery tracking. The UI explicitly disables sending. There is no live rider GPS, availability/capacity feed, geographical coverage map, provider reconciliation or new refund execution endpoint. Payment and refund records show the application's stored state. A saved assignment does not dispatch an order automatically.

Partner directories and existing portal lists retain their existing loading behavior. The newly searchable order, review, payment and contact views use database pagination. This UI branch does not implement the separate database/service architecture from the scalability branch.

## Verification and local preview

Run the normal Maven checks with Java 21:

```powershell
mvn -B test package
```

`AdminUiWorkspaceIntegrationTest` checks rendered screens, role boundaries, search filters, CSRF enforcement and the separation of courier updates from payment status. Fixture changes roll back after the test.

To review actual server-rendered HTML without production credentials or a running database:

```powershell
mvn -B '-Dui.preview.export=true' test
node tools/preview-admin.mjs
```

Open `http://127.0.0.1:8098/admin/`. This is a loopback-only static preview built from H2 test fixtures. POST actions are disabled; GET filters require the real application. Exported fixtures and screenshots stay under ignored `target/`.

Optional desktop/mobile browser checks use a locally installed Microsoft Edge and Playwright:

```powershell
npm install --prefix target/ui-browser --no-audit --no-fund --package-lock=false playwright@1.58.2
node tools/check-admin-ui.mjs
```

The preview server must be running. The checks cover 20 routes at 1440px and 390px, navigation, directory filters, JSON editors, pricing/coupon form associations and message preview controls. Screenshots and layout results are saved in `target/ui-browser-results/`. `PLAYWRIGHT_MODULE` can point to an existing Playwright `index.mjs` installation.

## Deployment

Deploy through the existing backend image pipeline after reviewing the branch. There is no Terraform change or schema migration in this UI update. Keep production's database, media volumes, environment configuration and payment secrets when replacing the backend image. The scalability branch remains separate.
