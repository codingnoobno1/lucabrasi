# 07 — Application, Network, Payment & Infrastructure Security Audit

## 1. Network & Host Hardening

| Control | Implementation | Verification |
|---|---|---|
| Azure NSG Least Privilege | Only TCP `80` and `443` open publicly; TCP `22` restricted to explicit `admin_ssh_allowed_cidrs` (validation blocks `0.0.0.0/0` and `*`); explicit `DenyAllOtherInbound` priority `4096` | `infra/terraform/main.tf`, `variables.tf` |
| Host UFW Firewall | Allows `22`, `80`, `443` BEFORE `--force enable` (never locks out operator) | `infra/terraform/cloud-init.yaml.tftpl` |
| SSH Hardening | `PermitRootLogin no`, `PasswordAuthentication no`, `PubkeyAuthentication yes`, `MaxAuthTries 4`, `fail2ban` active | `cloud-init.yaml.tftpl` |
| Docker Network Isolation | `postgres` attached ONLY to `internal: true` `db_net`; host port `5432` NEVER bound; verified by `health-check.sh` | `deploy/docker-compose.vm.yml`, `health-check.sh` |
| Non-Root Containers | Both Spring Boot (`10001:10001`) and Next.js (`10001:10001`) execute as non-root UIDs | Both `Dockerfile`s |
| Automatic OS Security Patches | `unattended-upgrades` enabled on Ubuntu 24.04 LTS | `cloud-init.yaml.tftpl` |

## 2. Spring Boot & Admin Security

| Control | Implementation | Status |
|---|---|---|
| Production Swagger Lockdown | `springdoc.api-docs.enabled=false`, `springdoc.swagger-ui.enabled=false` in `application-prod.yml` + blocked `404` in `Caddyfile` | Implemented |
| Actuator Lockdown | Exposes only `/actuator/health` with `show-details: never` and Kubernetes liveness/readiness probes | Implemented & Tested |
| Admin Authentication & Session | BCrypt password hashing, `HttpOnly`, `SameSite=Lax`, `Secure=true` cookies in prod, session fixation migration, max 2 concurrent sessions | Implemented & Tested |
| Admin Fail-Fast Bootstrap | `AdminBootstrapRunner` aborts startup in `prod` profile if `APP_ADMIN_PASSWORD` is missing, `< 12` chars, or default placeholder | Implemented |
| Admin Login Rate-Limiting & MFA | `AdminLoginRateLimitFilter` blocks brute-force bursts per IP (`8` attempts / `15` min) + optional RFC 6238 6-digit TOTP (`TotpUtil` + `login.html`) | Implemented & Tested |
| CSRF Protection | Enforced across all `/admin/**` Thymeleaf forms (`_csrf` token); disabled only for stateless `/api/v1/**` | Implemented & Tested |
| Media Upload Hardening | Extension allowlist, content-type check, file size cap (10 MB image / 25 MB video), **magic-byte signature validation**, UUID blob naming, `X-Content-Type-Options: nosniff`, `database-backups` blocked | Implemented & Tested |

## 3. Razorpay Payment & Order Integrity

| Control | Implementation | Status |
|---|---|---|
| Server-Side Price Calculation | Order subtotal, dealer coupon discount, delivery threshold, and total paise calculated strictly from PostgreSQL `products` & `dealer_coupons` (never trusting client totals) | Verified |
| Duplicate Order Protection | Unique `idempotency_key` column (`V3`) + client UUID generation in `checkout.tsx`; replays safely resume pending order without duplicating rows | Implemented & Tested |
| Checkout Verification | HMAC-SHA256 signature verification + server-side Razorpay capture status/amount verification before marking `PAID` | Verified |
| Webhook Verification | HMAC-SHA256 `X-Razorpay-Signature`, `payment_events` unique `provider_event_id` idempotency, **amount & currency (INR) verification**, and immutable `PAID` status (never downgraded to `FAILED`) | Implemented & Tested |
| Zero Secrets in Repo | `.gitignore` blocks `.env*`, `*.tfvars`, `*.tfstate*`, `*.pem`, `*.key`; Managed Identity eliminates Azure Storage keys; GitHub OIDC eliminates Azure SP client secrets | Verified |
