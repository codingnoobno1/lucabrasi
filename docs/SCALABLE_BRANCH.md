# Scalable backend development branch

`codex/scalable-backend` is an isolated development line based on the
production backend at commit `9c35be0`. It does not create Azure resources,
hold live data, or automatically deploy to the production VM.

## What is implemented

- Commerce depends on a `PaymentGateway` interface rather than directly on
  the Razorpay adapter. Razorpay remains the only implementation and existing
  payment routes and storage behavior are unchanged.
- A separate development-only payment database schema and a local Compose
  profile are included. They are not wired to the application; the commerce
  PostgreSQL database remains authoritative.
- Backend CI runs checks on pushes to this branch. Production deployment in
  the branch's workflow is restricted to `main`, including manual runs.
- An unreferenced Terraform module under `infra/modules/managed-postgres`
  sketches a private Azure PostgreSQL server. It creates no resources unless
  explicitly integrated and applied, and requires an existing delegated subnet
  and linked private DNS zone. Its password is sensitive and is stored in
  Terraform state; use an encrypted, access-controlled remote backend.

These are preparation steps, not a completed service split, managed database,
high-availability deployment, or tested production cutover. In particular,
the existing VM Compose file still hardcodes the local PostgreSQL host and the
deployment and backup scripts expect the local PostgreSQL container.
The module is not integrated with those scripts and must be validated in a
nonproduction environment before use. Check SKU availability and total cost.

## Keeping this branch current

The production and scalable branches will diverge if changes are made to
both. Regularly merge the latest `main` into this branch and run all tests.
Resolve code and Flyway migration conflicts before making changes. A branch is
not a backup: use independent, verified database backups for business data.

## Before switching production

1. Complete the payment data ownership, inbox/outbox, reconciliation and
   backfill work in `PAYMENT_DATABASE_SEPARATION.md`. Do not enable a separate
   payment database before those paths have been tested end to end.
2. Prepare and test external PostgreSQL connection configuration, TLS,
   migrations, secrets, networking, monitoring, backup and recovery. The
   production Compose, health-check, deployment and rollback scripts all need
   explicit changes before a managed database can be used.
3. Restore a recent production backup in a disposable, isolated staging
   environment. Verify row counts and payment state; never reuse production
   credentials or point test runners at the live database.
4. Test production-like load, concurrency, webhook retries and failure
   recovery. Run payment-provider test-mode end-to-end checks, including
   refunds. Determine the allowable downtime and data-loss window.
5. Reconcile this branch with current `main`. Produce a reviewed migration and
   rollback plan with separate backups, cost estimates and a maintenance
   window. Deploy only after its readiness checks pass.

Moving back to an earlier application image does not reverse database
migrations. Any schema change must have an explicit compatibility and recovery
plan.
