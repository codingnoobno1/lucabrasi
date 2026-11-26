# 04 — VM Capacity, Allocation & Budget Fallback Strategy

## 1. Automated Provisioning Fallback Hierarchy

Azure regions occasionally return transient `SkuNotAvailable`, `AllocationFailed`, or `ZonalAllocationFailed` errors even when a SKU is listed as unrestricted. `infra/scripts/deploy-production.ps1` automates safe failover across ranked eligible candidates without destroying Terraform state, Storage Accounts, or the Persistent Data Disk:

| Priority | Region | VM SKU | Arch | vCPU / RAM | Monthly Total (Incl. 18% GST) | Trigger Condition |
|---:|---|---|---|---:|---:|---|
| 1 (Primary) | `centralindia` | `Standard_B2als_v2` (Zone 1) | x64 | 2 / 4 GiB | ₹3,151.40 | Default target |
| 2 (Zone Switch) | `centralindia` | `Standard_B2als_v2` (Zone 2 or 3) | x64 | 2 / 4 GiB | ₹3,151.40 | `ZonalAllocationFailed` in Zone 1 |
| 3 (Arm64 Fallback) | `centralindia` | `Standard_B2pls_v2` (Zone 1/2/3) | Arm64 | 2 / 4 GiB | ₹2,970.93 | `SkuNotAvailable` on `Standard_B2als_v2` (rebuild GHCR images with `platform=linux/arm64`) |
| 4 (Manual Approval) | `centralindia` | `Standard_B2as_v2` (Zone 1/2/3) | x64 | 2 / 8 GiB | ₹5,169.40 | Requires explicit budget approval (>₹3,500 cap) |

## 2. Why `southindia` and `westindia` Are Not Auto-Selected

Live subscription discovery (`reports/azure-vm-candidates.json`) confirmed that in `Azure subscription 1`:
- `southindia` currently restricts `Standard_B2als_v2`, `Standard_B2ls_v2`, and `Standard_B2s` at the subscription/location level AND prices `Standard_B2als_v2` at ₹5,430.61/mo incl. GST.
- `westindia` lacks `Standard_B2als_v2`/`Standard_B2pls_v2` SKU availability in this subscription and restricts `Standard_B2s`.
- Therefore **`centralindia`** (all 3 availability zones open, 65 vCPUs available) is the sole budget-compliant Indian region today.

## 3. Data Preservation Guarantee During Fallback

- `azurerm_managed_disk.data` (`disk-lucabrasi-prod-data-01`) and `azurerm_storage_account.media` both enforce `lifecycle { prevent_destroy = true }`.
- Switching from `Standard_B2als_v2` to `Standard_B2pls_v2` (or scaling up to `Standard_B2as_v2`) reattaches the **exact same LUN 0 data disk**, preserving PostgreSQL tables, orders, reviews, and Caddy TLS certificates intact.

## 4. Ultra-Budget Contingency Reference (Not Needed Today)

Because both `Standard_B2als_v2` (₹3,151.40/mo) and `Standard_B2pls_v2` (₹2,970.93/mo) meet all `>= 2 vCPU / >= 4 GiB` and `<= ₹3,500/mo` rules today, no architectural compromise is required. Should future Azure India retail pricing ever push 4 GiB VMs above ₹3,500/mo, the documented options (requiring explicit approval) are:
- **Alternative A:** Keep `Standard_B2als_v2` + approve higher monthly cap.
- **Alternative B:** Host Next.js storefront externally on free/low-cost edge hosting (Cloudflare/Vercel) and run only Spring Boot + PostgreSQL on a smaller VM (2 GiB).
- **Alternative C:** Apply a 1-Year Azure Reserved Instance on `Standard_B2als_v2` after 90 days of proven revenue (~30–40% compute savings, lowering total cost to ~₹2,450/mo incl. GST).
