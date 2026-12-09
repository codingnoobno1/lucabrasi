# Payment database separation: staged implementation

The existing commerce database remains authoritative. The new schema is a
development foundation only: the application does not read or write it yet,
and this change does not provision, migrate, or cut over production payments.

For local development, `docker compose -f deploy/docker-compose.local.yml
--profile payments up -d` starts a separate PostgreSQL instance on
127.0.0.1:5433. Its named volume is independent of the commerce volume. The
initial SQL runs only when that payment volume is first created; future schema
changes need a payment-specific Flyway migration runner.

## Required work before cutover

1. Implement a payment module with its own connection pool, credentials and
   migration runner. Keep the existing storefront API contract.
2. Persist verified webhook deliveries to an inbox with a unique provider event
   ID. Persist state transitions and their outbox messages in one payment
   transaction. Use retries and idempotent consumers; never depend on a
   transaction spanning two independent PostgreSQL databases.
3. Make commerce consume payment events idempotently and reconcile each payment
   with Razorpay. Handle duplicate, delayed and out-of-order events, provider
   timeouts, refunds, failed delivery and worker restarts explicitly.
4. Backfill existing order/payment identifiers and historical events from a
   consistent snapshot. Compare balances and counts before any cutover.
5. Provision separately secured production storage and credentials, monitoring,
   independent encrypted backups, and a tested restore procedure. The current
   backup script covers only the commerce database.
6. Test against PostgreSQL and Razorpay's test environment, including failure
   injection, concurrent webhook/checkout verification and restore drills.
   Release behind a disabled-by-default flag with a documented rollback plan.

Do not store card details, provider secrets, or unnecessary customer data in
the payment database. Raw webhook payloads may contain personal information;
restrict access and establish retention before enabling inbox persistence.
