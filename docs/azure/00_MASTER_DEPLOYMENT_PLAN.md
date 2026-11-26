# 00 — Luca Brasi Master Azure Production Deployment Plan

**Status:** `Pending` (Awaiting explicit user approval to provision billable Azure resources)  
**Provisioned Resources:** None (`provisioned: false`)  
**Target Subscription:** `Azure subscription 1` (`69c3129e-7042-4dd1-9603-a2a8070380f9`)  
**Selected Region:** `centralindia` (Pune) — Zones `1, 2, 3` unrestricted  
**Selected Primary VM:** `Standard_B2als_v2` (2 vCPU, 4 GiB RAM, x64 AMD, Linux PAYG, non-Spot)  
**Selected Fallback #1:** `Standard_B2pls_v2` (2 vCPU, 4 GiB RAM, Arm64, Linux PAYG, non-Spot)  
**Estimated Monthly Total (incl. 18% GST):** **₹3,151.40 / month** (`Standard_B2als_v2`) or **₹2,970.93 / month** (`Standard_B2pls_v2`)  
**Budget Cap Compliance:** **WITHIN BUDGET** (Preferred ₹2,500–₹3,200/mo; Hard cap ₹3,500/mo incl. 18% GST)

---

## 1. End-to-End Target Architecture

```text
Internet Customers & Search Bots
  └─> Cloudflare DNS + Free CDN (DDoS protection, static caching, WAF rules)
        └─> Azure Static Standard IPv4 Public IP (centralindia, ₹347.55/mo)
              └─> Azure NSG (TCP 80, 443 public; TCP 22 restricted to admin CIDR only)
                    └─> Azure Linux VM: vm-lucabrasi-prod-01 (Standard_B2als_v2, 2 vCPU / 4 GiB RAM)
                          └─> Caddy 2.9 Reverse Proxy (Auto-TLS, Security Headers, Single Domain)
                                ├── /*                 ──> storefront:3000 (Next.js 16 Standalone, 640m cap)
                                ├── /api/v1/*          ──> backend:8080 (Spring Boot 3.4.3, 1024m cap)
                                ├── /admin, /admin/*   ──> backend:8080 (Native Thymeleaf Admin UI)
                                ├── /media/*           ──> backend:8080 (Azure Blob / Local Media Proxy)
                                └── /api/v1/payments/webhook ──> backend:8080 (HMAC-SHA256 Verified)
                                      │
                                      ├── [db_net internal] ──> postgres:5432 (PostgreSQL 16, 640m cap)
                                      │     └─ Mounted on Separate Persistent 32 GiB SSD (/var/lib/lucabrasi)
                                      │
                                      └── [SystemAssigned Managed Identity] ──> Azure Storage Account (Hot LRS)
                                            ├── product-images       (public blob read)
                                            ├── product-videos       (public blob read)
                                            ├── promotional-banners  (public blob read)
                                            └── database-backups     (STRICTLY PRIVATE — pg_dump + sha256)
```

## 2. Mandatory Guardrails Enforced

1. **Cost Discipline:** Zero enterprise-bloat Azure services (no AKS, Front Door, App Gateway, ACR, NAT Gateway, Bastion, Firewall, Managed Redis, Managed PostgreSQL, or unrestricted paid Log Analytics). Container images hosted on **GHCR (free)**. Automated **Azure Consumption Budget** alerts at 50%, 75%, 90% actual and 100% forecasted of ₹3,500/mo.
2. **Production Integrity:** No Azure Spot VMs. Minimum **2 vCPU / 4 GiB RAM** guaranteed. Persistent PostgreSQL data, backups, and TLS certificates reside on a **separate 32 GiB Standard SSD Managed Data Disk** (`lifecycle { prevent_destroy = true }`) that survives VM rebuilds and SKU changes.
3. **Zero Silent Mock Fallbacks:** Production Next.js storefront (`NEXT_PUBLIC_STRICT_BACKEND=true`) never falls back to mock prices, fake coupons, or fake orders when Spring Boot is unreachable.
4. **Payment & Order Integrity:** Server-side Razorpay signature + capture verification, webhook HMAC-SHA256 verification + amount/currency check + `payment_events` idempotency table, client `idempotencyKey` duplicate-order prevention, and `PAID` status immutability.
5. **No Billable Provisioning Without Approval:** All Terraform code, scripts, and reports are ready; `terraform apply` has NOT been run.

## 3. Repository Deliverables Map

- **Backend Repository (`F:\projects\lucabrasi-backend`):**
  - Application hardening (`pom.xml`, `application*.yml`, `V3__production_hardening_and_blob_media.sql`, Azure Blob Storage + Managed Identity, Magic-Byte upload validation, Admin login rate-limit + TOTP MFA, Order idempotency & hardened Razorpay webhooks).
  - Modular Terraform (`infra/terraform/{versions,providers,variables,main,storage,identity,budget,outputs}.tf`, `cloud-init.yaml.tftpl`, `terraform.tfvars.example`).
  - Automated Azure discovery & deployment scripts (`infra/scripts/{select-azure-vm.py,select-azure-vm.ps1,check-azure-quota.ps1,estimate-azure-cost.py,deploy-production.ps1,verify-deployment.ps1}`).
  - Production container stack (`Dockerfile`, `deploy/docker-compose.vm.yml`, `deploy/Caddyfile`, `deploy/.env.production.example`).
  - VM operational scripts (`deploy/scripts/{backup-postgres.sh,restore-postgres.sh,deploy.sh,rollback.sh,health-check.sh,migrate-media.sh}`).
  - Load test suite (`load-tests/k6-storefront.js`), CI/CD (`.github/workflows/ci-and-deploy.yml`), 14 Azure docs (`docs/azure/00..13`), and 5 JSON audit reports (`reports/*.json`).
- **Frontend Repository (`F:\projects\LUCABRASI`):**
  - Production-safe API & checkout (`src/lib/storefront-api.ts`, `src/components/checkout.tsx`, `src/components/shop.tsx`, live SSR `/product/[slug]` & dynamic OpenGraph image, `/api/health`).
  - Multi-stage standalone `Dockerfile`, `.dockerignore`, `.env.production.example`, `.github/workflows/ci.yml`, and `.github/workflows/build-container.yml`.
