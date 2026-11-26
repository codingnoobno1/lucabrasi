# 12 — Phased Vertical & Horizontal Scaling Strategy

The launch architecture (`Standard_B2als_v2` single VM + Azure Blob + Cloudflare) is deliberately built with clean boundaries so Luca Brasi can scale smoothly without re-architecting application code.

## Scaling Triggers & Roadmap

| Stage | Monthly Traffic / Orders | Trigger Metrics | Infrastructure Upgrade | Est. Monthly Cost (Incl. 18% GST) |
|---|---|---|---|---:|
| **Phase 1: Launch (Current)** | 0 – 25,000 sessions/mo · up to ~500 orders/mo | Launch budget <= ₹3,500/mo | Single `Standard_B2als_v2` (2c/4G) + 32+32G SSD + Blob Hot LRS + Cloudflare Free | **₹3,151 / mo** |
| **Phase 1b: 1-Yr Savings** | Stable launch (>90 days) | Consistent baseline load | Purchase 1-Year Azure Reserved Instance on `Standard_B2als_v2` (~35% compute discount) | ~₹2,450 / mo |
| **Phase 2: Vertical Scale** | 25k – 100k sessions/mo · 500–2,500 orders/mo | Sustained RAM > 80%, swap active, or p95 > 1s during promos | Resize VM in-place to `Standard_B2as_v2` (2c/8G) or `Standard_D2as_v5` (2c/8G); **reattach exact same 32 GiB persistent data disk** (zero data migration!); expand JVM `-Xmx1536m` & Postgres `shared_buffers=512MB` | ₹5,169 – ₹5,694 / mo |
| **Phase 3: Decoupled Database** | 100k – 300k sessions/mo · 2,500–10,000 orders/mo | Postgres CPU/IOPS contention during heavy catalog + checkout bursts | Migrate PostgreSQL to Azure Database for PostgreSQL Flexible Server (Burstable `B1ms`/`B2s`, automated PITR); update `DB_URL` only — zero Spring Boot code changes! | ₹8,500 – ₹12,500 / mo |
| **Phase 4: Horizontal Storefront & API** | 300k+ sessions/mo · High-concurrency festive sales | Single VM CPU saturation | Move Next.js storefront to Cloudflare/Vercel or Azure Container Apps (stateless); add Redis session store for Spring Boot; enable multi-replica backend behind load balancer + Azure Blob CDN custom domain | ₹18,000+ / mo |

## Architectural Choices That Make Scaling Painless

1. **Stateless Media Layer:** All product images/videos live in Azure Blob Storage, not locked to local container filesystems.
2. **Externalized Persistent Data Disk:** Resizing `vm_size` in Terraform preserves `/var/lib/lucabrasi` with minimal downtime (<3 min VM reboot).
3. **Clean API Separation:** `INTERNAL_API_BASE_URL` / `NEXT_PUBLIC_API_BASE_URL` allows moving Next.js off-VM anytime via environment variable change alone.
4. **Database Indexes Already Ready (`V3`):** Composite indexes on `products(active, category_id)`, `customer_orders(created_at)`, `customer_orders(payment_status)`, `product_reviews(product_id, approved)`, and unique indexes on `idempotency_key` & Razorpay IDs prevent full-table scans as order history grows.
