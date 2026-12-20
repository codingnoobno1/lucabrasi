# Customer accounts and Azure SMTP

Customers register with their name, phone, email, password and confirmation, delivery address, city, state, PIN and optional landmark, then verify a six-digit email code. No account is created until verification succeeds. Returning customers can sign in with their password or an email code. Customer identities never grant staff or partner roles. See [the current release report](CUSTOMER_ACCOUNTS_RELEASE.md) for deployed image tags and validation.

## Security and persistence

- Codes expire after 10 minutes, allow five attempts, and are invalidated on resend. Only keyed HMAC digests are stored; the key lives in server configuration.
- Database row locks make simultaneous verification single-use. Rate-limit decisions commit before the OTP transaction, avoiding nested connection-pool exhaustion.
- Sending limits are shared through PostgreSQL: six requests per email per hour, a 60-second resend delay, 30 per IP per hour, and a configurable global budget (currently 10 per hour, at least 12 seconds apart).
- Verification attempts are limited to 120 per IP per hour. These are application protections in addition to Azure provider quotas.
- Passwords use the existing password encoder. Signup requires matching confirmation, at least 12 characters and at most 72 UTF-8 bytes. Password login is limited to 20 attempts per email and 120 per IP per hour; invalid credentials use the same public error.
- Session tokens contain 256 random bits. Only token digests are persisted. The browser receives a Secure, HttpOnly, SameSite=Lax, host-only cookie, with a seven-day expiry and at most five active sessions per account.
- Customer API writes require CSRF tokens. Staff sessions and customer sessions are separate. Logout revokes the server session.
- New signed-in purchases use a customer-specific, CSRF-protected order endpoint. Its email must match the verified account. Historical guest orders are not attached by an unverified email match.
- Orders are paginated and selected by the authenticated account ID, never a client-supplied account ID.
- Expired challenge, session and rate-limit records are removed hourly after a short cleanup buffer.

## Azure resources

Resource group: rg-lucabrasi-prod. Email service: email-lucabrasi-prod. Communication service: acs-lucabrasi-prod. Data location: India. Domain: AzureManagedDomain.

The resource template at deploy/email/azure-email.json reproduces the email service, domain, linked communication service and SMTP username. It requires the Entra application ID. The application and its resource-scoped role assignment must exist first.

The SMTP Entra identity has the custom role "Luca Brasi SMTP Sender" scoped only to acs-lucabrasi-prod. Its three management actions follow the Azure SMTP authentication requirements: CommunicationServices/Read, CommunicationServices/Write and EmailServices/write. It has no subscription-wide role assignment.

SMTP host smtp.azurecomm.net, port 587, STARTTLS required, with certificate hostname verification. Authentication from the production VM was checked without sending an email.

The sender address remains DoNotReply at the Azure-managed azurecomm.net domain. At the owner's request, its Azure sender resource display name was changed from `DoNotReply` to `Luca Brasi International`. The application already supplies this same name in its From header; the provider configuration now matches. The ARM template now declares this branding too. No application rollout, sender-address change or new resource was needed. Azure readback and ARM template validation succeeded; no real test email was sent during this configuration change.

Custom-domain setup was deferred by the owner. Public DNS currently returns NXDOMAIN for `lucabrasiinternational.com`; do not claim that a branded address exists or that inbox placement is fixed. The existing Azure domain's Domain/SPF/DKIM/DKIM2/DMARC verification states were all `Verified` during this check. Display-name branding does not change sender authentication or guarantee inbox placement.

Azure-managed sending is limited to 10 emails/hour; higher volume requires a verified custom domain and appropriate quota. See https://learn.microsoft.com/en-us/azure/communication-services/concepts/service-limits#email and https://learn.microsoft.com/en-us/azure/communication-services/quickstarts/email/send-email-smtp/smtp-authentication.

## Server configuration

Set CUSTOMER_AUTH_ENABLED=true only after SMTP is provisioned. Required values are CUSTOMER_OTP_SECRET (at least 32 random characters), SMTP_USERNAME, SMTP_PASSWORD and MAIL_FROM_ADDRESS. Optional values are SMTP_HOST, SMTP_PORT and CUSTOMER_MAX_EMAILS_PER_HOUR. Do not put credentials in Git, frontend variables, PRs, logs or infrastructure outputs.

Production credentials are kept in /etc/lucabrasi/.env.production, root-only mode 600. The SMTP application credential expires on 2027-06-10; rotate it before that date. Changing CUSTOMER_OTP_SECRET revokes existing codes and sessions.

The application fails startup if enabled with incomplete configuration. Disabled accounts return an unavailable state; guest checkout remains available. Provider errors do not expose SMTP details.

## Rollout and rollback

Back up PostgreSQL before rollout. V7 adds tables, an optional order ownership column and indexes; it does not rewrite guest ownership or payment records. Deploy the new backend before/with the storefront and sync docker-compose.vm.yml and Caddyfile. Health-check both services and confirm /api/v1/customer/config reports enabled.

Use only inventory-compatible immutable image tags when rolling back the current application; the deployment guard refuses older backends after inventory migration V12. Keep additive schemas through V13 in the database. Do not run destructive down-migrations in production.

## Verification

CustomerAccountIntegrationTest covers activation, hashed secrets, replay, expiry, attempts, concurrency, CSRF cookie/header validation, logout, session expiry, staff isolation and customer order ownership. CI additionally runs it against PostgreSQL 16.

The current storefront harness, tools/check-customer-account.mjs, passed thirteen browser flows on the exact release images using PostgreSQL and a private STARTTLS SMTP sink. It covers registration, spaced code pastes, activation, password login, logout, first-time sign-in completion, saved profiles, checkout autofill and mobile layouts. Live checks were read-only. A real inbox delivery and completed OTP flow should be checked by a user initiating registration; an SMTP sink does not prove production inbox placement.
