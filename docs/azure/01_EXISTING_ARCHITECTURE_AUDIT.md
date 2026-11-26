# 01 — Existing Architecture Audit & Production Remediation Log

## 1. Baseline Repository Inspection

| Repository | Local Path | Baseline Commit Inspected | Tech Stack |
|---|---|---|---|
| Backend | `F:\projects\lucabrasi-backend` | `884ad9c` (`main`) | Java 21, Spring Boot 3.4.3, JPA, Security, Thymeleaf, Flyway, PostgreSQL 16 |
| Frontend | `F:\projects\LUCABRASI` | `9bc36c4` (`main`) | Next.js 16.2.0 (App Router, Turbopack), React 19.2, TypeScript 5.9 |

All existing business functionality (10 categories with 5 launch + 5 provisioned, 5 signature products, 20 dealer coupons `LBI-DEALER-01..20`, dynamic pricing & audit log, Razorpay checkout/webhooks, 6-stage order tracking, reviews, dealer enquiry ₹35k/₹60k/₹1.5L tiers, native Thymeleaf Admin UI, Royal Blue Prestige & Noir Champagne themes, dynamic OpenGraph social sharing) was preserved intact.

## 2. Production Gaps Identified & Fixed

| # | Area | Finding in Baseline (`884ad9c` / `9bc36c4`) | Production Remediation Implemented | Status |
|---|---|---|---|---|
| 1 | Azure VM Sizing | `variables.tf` defaulted to `Standard_B1ms` (1 vCPU / 2 GiB RAM) | Upgraded to verified `Standard_B2als_v2` (2 vCPU / 4 GiB RAM) in `centralindia` with `Standard_B2pls_v2` Arm64 fallback | Implemented |
| 2 | Persistent Storage | Single 30 GiB OS disk held OS + PostgreSQL + uploads | Split into 32 GiB Standard SSD OS + 32 GiB Standard SSD Persistent Data Disk (`/var/lib/lucabrasi`, `prevent_destroy = true`) at ₹0 extra cost | Implemented |
| 3 | Media Durability | Only `LocalMediaStorageService` existed | Added `AzureBlobMediaStorageService` (`DefaultAzureCredential` Managed Identity), `MediaValidationUtil` (magic-byte check), V3 metadata columns, and `migrate-media.sh` | Implemented & Tested |
| 4 | Single-Domain Routing | `docker-compose.vm.yml` only ran backend + postgres + caddy (no Next.js service) | Added `storefront` service, single-domain Caddy routing (`/` -> Next.js, `/api/v1/*`, `/admin*`, `/media/*` -> Spring Boot), `proxy_net`/`db_net` isolation, and memory limits | Implemented |
| 5 | Frontend Mock Fallback | `storefront-api.ts` & `checkout.tsx` silently fell back to seed catalog / fake enquiry/review success when API unreachable | Separated `INTERNAL_API_BASE_URL` vs `NEXT_PUBLIC_API_BASE_URL`, enforced `IS_STRICT_BACKEND` in production, paused checkout on backend outage, added `/api/health` | Implemented & Tested |
| 6 | Duplicate Orders & Webhook Hardening | No client `idempotencyKey`; webhook didn't assert amount/currency | Added `idempotency_key` unique index (V3), client UUID idempotency replay in `OrderService` + `checkout.tsx`, and webhook amount/currency verification | Implemented & Tested |
| 7 | Admin Security | Weak bootstrap password allowed in prod; no login rate-limiting; Swagger enabled by default | Added `application-prod.yml` (disables Swagger/OpenAPI, enforces secure cookies), fail-fast strong admin password check, `AdminLoginRateLimitFilter`, and optional RFC 6238 TOTP MFA | Implemented & Tested |
| 8 | CI/CD & Rollback | Mutable `:latest` Docker tag, no Trivy scan, no auto-rollback | Immutable `sha-<12>` GHCR tags, Trivy scanning, release manifests, concurrency locks, OIDC deploy, and `deploy.sh` + `rollback.sh` | Implemented |
| 9 | Cost Governance | No Azure Consumption Budget or dynamic VM discovery | Added `budget.tf` (50/75/90/100% alerts on ₹3,500) + `select-azure-vm.py` + `estimate-azure-cost.py` | Implemented & Verified |
