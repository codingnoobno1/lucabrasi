# Customer registration and sign-in

The customer flow collects name, Indian mobile number, email, password and confirmation, address, city, state, delivery PIN, and an optional landmark. A customer account is created only after email-code verification. Passwords are hashed using the existing password encoder; pending registrations contain a hash and are cleared after consumption. Customer sessions and staff identities remain separate.

`POST /api/v1/customer/code` accepts `email`, `register`, and a `registration` object for signup. `POST /api/v1/customer/verify` accepts the challenge and six-digit code. Verified sign-in for an unknown email returns `409 REGISTRATION_REQUIRED` without consuming the challenge or creating a session. The same code can complete a detailed registration, avoiding another email. An incorrect code never reveals whether an account exists. Resends invalidate older codes; expiry and attempt limits remain enforced.

`POST /api/v1/customer/login` supports password sign-in for verified accounts. Wrong email/password responses are identical; attempts are limited by both IP and email using shared PostgreSQL counters. Authentication mutations require the existing customer CSRF token. Session cookies remain Secure, HttpOnly and SameSite=Lax. Legacy accounts without passwords retain email-code access.

The storefront has separate `/account/create` and `/account/sign-in` pages. It handles spaced code pastes, password confirmation, saved private profile details, and checkout address autofill. Passwords stay in form memory and are never written to browser storage. The email template timestamps requests, separates request subjects, and explains that only the newest requested code works.

## Test stock

At the owner's explicit request, the existing 169 units were randomly divided across 70 existing size/colour combinations. Each product total was preserved: shoes 38, blazer 12, shirts 64, vests 8, trunks 47. These are synthetic test counts, not physical inventory certification. All changes have stocktake audit entries. Nine separate demo products remain blocked from checkout.

The one-time script `deploy/scripts/allocate-test-variant-stock.sql` was tested against a restored PostgreSQL backup before applying it to production. Its guards refuse to run once the original unassigned pool changes. The backup immediately before allocation was `lucabrasi_20261220T144620Z.dump`, uploaded and verified in Azure Blob. Replace test counts with actual counts before fulfilling real orders; do not rerun this script to reset purchased stock.

## Email delivery

The configured sender currently uses an Azure-managed `azurecomm.net` domain. Application changes cannot guarantee inbox placement. Microsoft recommends a custom authenticated domain for production workloads; domain ownership, sender setup and DNS access are required before changing the sender. No SMTP credentials or OTP keys were changed by this release. See [Azure email domain guidance](https://learn.microsoft.com/en-us/azure/communication-services/concepts/email/email-quota-increase).

## Validation

Deployed successfully to Azure at `2026-12-20T15:16:17Z`, using backend `sha-9125e97505d5` and storefront `sha-68bc047c4a8b`. Production migrated from schema 12 to 13. Checkout was reopened after successful live checks. All four production services remain healthy.

- Fresh GitHub CI passed all 85 current backend tests, plus the PostgreSQL integration subset and payment SDK contracts. [Backend run](https://github.com/codingnoobno1/lucabrasi/actions/runs/50641422463). The complete local PostgreSQL 16.16 run also passed with zero failures/errors; its 86 results include one stale compiled test no longer present in source.
- Frontend lint, TypeScript and production build passed. [Frontend image build](https://github.com/codingnoobno1/shoes_startup/actions/runs/50641732921).
- Thirteen interactive browser flows passed against these exact images, including signup, password confirmation, SMTP delivery over STARTTLS, spaced OTP pasting, session/logout checks, password sign-in, checkout autofill, first-time sign-in registration completion without another email, and mobile layout. The SMTP sink and truststore were isolated and disposable; no test emails went to real inboxes.
- Read-only live desktop/mobile smoke checks passed with no browser errors. Accounts are enabled; signed-out profile access returns 401; both form pages and the allocated real product's buy button work. No live email or payment was initiated during verification.
- The final pre-deploy backup was `lucabrasi_20261220T151525Z.dump` (108197 bytes), verified in daily and weekly Azure Blob storage. Existing order counts and aggregate totals remained unchanged. Live inventory had 70 real variants, 169 units and zero reservations immediately after the release.
- Temporary staging containers, database, private email sink, certificates, network and SSH tunnel were removed. No new paid Azure resources were provisioned.

Browser reports and screenshots are retained locally in backend `target/customer-account-browser/` and `target/customer-account-live/`. Follow-up documentation/test-harness commits do not change the deployed application image tags above.
