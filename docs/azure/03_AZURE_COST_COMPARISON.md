# 03 — Azure Monthly & Annual Cost Breakdown (Live INR Pricing)

**Source:** Official Azure Retail Prices API (`https://prices.azure.com/api/retail/prices?currencyCode=INR`) queried live on `2026-11-26` (`reports/azure-cost-estimate.json`, `unknown_cost_items: []`).  
**Billing Model:** Pay-As-You-Go Linux, 24×7 (`730 hours/month`), **NO Spot VMs**, **NO upfront reservation commitments**.

## 1. Primary Recommended Stack (`Standard_B2als_v2`, `centralindia`, x64, 2 vCPU / 4 GiB)

| Cost Component | Azure Meter / Specification | Live Unit Rate (INR) | Monthly Cost (INR) |
|---|---|---:|---:|
| Linux VM Compute | `Standard_B2als_v2` (730 hrs, Linux PAYG) | ₹2.3426 / hr | ₹1,710.10 |
| OS Managed Disk | 32 GiB Standard SSD (`E4 LRS Disk`) | ₹251.40 / mo | ₹251.40 |
| Persistent Data Disk | 32 GiB Standard SSD (`E4 LRS Disk`, `/var/lib/lucabrasi`) | ₹251.40 / mo | ₹251.40 |
| Disk Transactions | Estimated Standard SSD I/O transactions | Est. small store | ₹25.00 |
| Static Public IPv4 | Standard IPv4 Static Public IP (730 hrs) | ₹0.4761 / hr | ₹347.55 |
| Azure Blob Storage | 20 GB Hot LRS (15 GB media + 5 GB DB backups) | ₹1.9046 / GB | ₹38.09 |
| Azure Blob Operations | 50K Hot LRS Writes (₹5.2376/10K) + 500K Hot Reads (₹0.4190/10K) | Live API rates | ₹47.14 |
| Outbound Internet Egress | First 100 GB/month free from Azure (+ Cloudflare free CDN) | ₹11.4275/GB after 100 GB | ₹0.00 |
| Monitoring & Logging | Container JSON log rotation + Azure Activity Log | Free tier | ₹0.00 |
| **Subtotal (Excl. GST)** | | | **₹2,670.68** |
| **Estimated GST (18%)** | Standard Indian cloud services GST | 18% | **₹480.72** |
| **Total Monthly Cost (Incl. 18% GST)** | **Budget Cap: ₹3,500/mo · Preferred: ₹2,500–₹3,200/mo** | | **₹3,151.40** |
| **Total Annual Cost (Incl. 18% GST)** | 12 months PAYG | | **₹37,816.80** |

## 2. Side-by-Side Comparison: Primary x64 vs Fallback Arm64 vs Disk Layouts

| Configuration | Region | Arch | VM 730h (INR) | Pre-GST (INR) | GST 18% (INR) | Monthly Total (INR) | Annual Total (INR) | Budget Status |
|---|---|---|---:|---:|---:|---:|---:|---|
| **`Standard_B2als_v2` (32+32 GiB SSD)** | `centralindia` | x64 | ₹1,710.10 | ₹2,670.68 | ₹480.72 | **₹3,151.40** | **₹37,816.80** | **PREFERRED & ELIGIBLE** |
| `Standard_B2als_v2` (Single 64 GiB SSD) | `centralindia` | x64 | ₹1,710.10 | ₹2,670.69 | ₹480.72 | ₹3,151.41 | ₹37,816.92 | Eligible (less safe DR) |
| **`Standard_B2pls_v2` (32+32 GiB SSD)** | `centralindia` | Arm64 | ₹1,557.16 | ₹2,517.74 | ₹453.19 | **₹2,970.93** | **₹35,651.16** | **CHEAPEST ELIGIBLE** |
| `Standard_B2as_v2` (2c/8G Future Scale) | `centralindia` | x64 | ₹3,420.20 | ₹4,380.85 | ₹788.55 | ₹5,169.40 | ₹62,032.80 | Phase 2 Vertical Scale |

> **Key Disk Insight:** Two 32 GiB `E4` Standard SSDs cost **₹502.80/mo**, which is **₹0.01 cheaper** than a single 64 GiB `E6` Standard SSD (**₹502.81/mo**), while giving complete disaster-recovery separation between the OS and persistent PostgreSQL data!

## 3. Avoided Paid Services Savings Summary

By using Caddy + Cloudflare Free + GHCR Free + Single-VM Docker Compose instead of managed Azure PaaS services:
- Avoided Azure Database for PostgreSQL Flexible Server (~₹2,500–₹4,500/mo saved)
- Avoided Azure Container Registry (~₹420/mo saved)
- Avoided Azure Front Door / Application Gateway (~₹3,000–₹15,000/mo saved)
- Avoided Azure Bastion / NAT Gateway / Firewall (~₹6,000+/mo saved)
- **Total monthly savings vs enterprise Azure PaaS:** **>₹12,000–₹25,000/month**.
