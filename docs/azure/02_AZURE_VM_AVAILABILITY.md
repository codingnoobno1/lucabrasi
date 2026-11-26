# 02 — Live Azure Subscription, Region, Quota & VM SKU Availability

**Discovery Timestamp (UTC):** `2026-11-26T16:26:02Z`  
**Source Machine Report:** `reports/azure-vm-candidates.json`  
**Mode:** Strictly read-only (`az account`, ARM `Microsoft.Compute/skus`, ARM `usages`, Azure Retail Prices API INR)

## 1. Subscription & Regional Discovery

- **Active Subscription:** `Azure subscription 1` (`69c3129e-7042-4dd1-9603-a2a8070380f9`) — State: `Enabled`
- **Tenant ID:** `bbdf2b2b-f720-4f25-812a-833fbe9c924c`
- **Secondary Enabled Subscription Found:** `Azure subscription` (`3dd31443-95f9-4c52-b7e5-0794fac2d5d6`)
- **Registered Resource Providers:** `Microsoft.Compute`, `Microsoft.Network`, `Microsoft.Storage` (`Registered`); `Microsoft.KeyVault`, `Microsoft.OperationalInsights` (`NotRegistered` — not required for launch).
- **Available Indian Regions Evaluated:** `centralindia` (Primary), `southindia`, `westindia`.
- **Total Regional vCPU Quota (all 3 India regions):** `65` limit / `0` used / **`65` available**.

## 2. Live VM SKU Availability Matrix (>= 2 vCPU, >= 4 GiB RAM, Non-Spot)

| Region | SKU | Arch | vCPU / RAM | Zones Avail | Family Quota Avail | Linux PAYG 730h (INR) | Full Stack + 18% GST (INR) | Status |
|---|---|---|---|---|---:|---:|---:|---|
| **`centralindia`** | **`Standard_B2als_v2`** | **x64** | **2 / 4 GiB** | **1, 2, 3** | **65** | **₹1,710.10** | **₹3,151.40** | **ELIGIBLE (Selected Primary)** |
| **`centralindia`** | **`Standard_B2pls_v2`** | **Arm64** | **2 / 4 GiB** | **1, 2, 3** | **65** | **₹1,557.16** | **₹2,970.93** | **ELIGIBLE (Fallback #1)** |
| `centralindia` | `Standard_B2ls_v2` | x64 | 2 / 4 GiB | 1, 2, 3 | 65 | ₹3,114.33 | ₹4,808.39 | Exceeds ₹3,500 cap |
| `centralindia` | `Standard_B2s` | x64 | 2 / 4 GiB | Restricted | — | ₹3,114.33 | ₹4,808.39 | Location-restricted & >₹3,500 |
| `centralindia` | `Standard_B2as_v2` | x64 | 2 / 8 GiB | 1, 2, 3 | 65 | ₹3,420.20 | ₹5,169.40 | Future vertical scale target (>₹3,500) |
| `centralindia` | `Standard_D2as_v5` | x64 | 2 / 8 GiB | 1, 2, 3 | 65 | ₹3,865.09 | ₹5,694.34 | Exceeds ₹3,500 cap |
| `centralindia` | `Standard_F2s_v2` | x64 | 2 / 4 GiB | Restricted | — | ₹5,909.00 | ₹8,106.00 | Location-restricted & >₹3,500 |
| `southindia` | `Standard_B2als_v2` | x64 | 2 / 4 GiB | Restricted | — | ₹3,684.00 | ₹5,430.61 | Location-restricted & >₹3,500 |
| `southindia` | `Standard_B2ls_v2` | x64 | 2 / 4 GiB | Restricted | — | ₹4,081.00 | ₹5,898.18 | Location-restricted & >₹3,500 |
| `westindia` | `Standard_B2s` | x64 | 2 / 4 GiB | Restricted | — | ₹4,102.00 | ₹5,973.27 | Location-restricted & >₹3,500 |

## 3. Rejected Under-Sized SKUs (Documented for Reference Only)

Per mandatory Section 4 policy, the full production stack (`Next.js + Spring Boot + PostgreSQL + Caddy`) is **never** automatically downgraded below 2 vCPU / 4 GiB RAM:
- `Standard_B2ats_v2` (2 vCPU / 1 GiB RAM, `centralindia`): ₹1,638/mo — rejected (`1 GiB < 4 GiB` OOM risk).
- `Standard_B2pts_v2` (2 vCPU / 1 GiB RAM, `centralindia`): ₹1,593/mo — rejected (`1 GiB < 4 GiB` OOM risk).
- `Standard_B1ms` (1 vCPU / 2 GiB RAM, `centralindia`): ₹2,971/mo — rejected (`1 vCPU / 2 GiB` costs the **exact same** as 2 vCPU / 4 GiB `Standard_B2pls_v2`!).

## 4. Why `centralindia` + `Standard_B2als_v2` Wins

1. **Unrestricted in all 3 Availability Zones (`1, 2, 3`)** with **65/65** family vCPU quota immediately available.
2. **Lowest latency** across North/Central/West India (including Yamuna Nagar HQ, Delhi NCR, Mumbai, Bengaluru).
3. **Native `x64` (`linux/amd64`) parity** with free GitHub Actions runners (`ubuntu-latest`) — ~60s builds with zero QEMU emulation.
4. **Full stack incl. 18% GST = ₹3,151.40/month**, inside the preferred **₹2,500–₹3,200** window and **₹348.60 below** the ₹3,500 ceiling.
