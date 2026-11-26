# 05 — Single-VM Docker Compose & Caddy Reverse Proxy Architecture

## 1. Container Topology & Memory Budget (4 GiB RAM + 2 GiB Swap)

Defined in `deploy/docker-compose.vm.yml`:

| Container | Base Image | Memory Cap | CPU Limit | Exposed Ports | Networks | Healthcheck |
|---|---|---:|---:|---|---|---|
| `lucabrasi-caddy` | `caddy:2.9-alpine` | `128m` | `0.50` | Host `80`, `443` | `proxy_net` | `http://127.0.0.1:2019/config/` |
| `lucabrasi-storefront` | `node:22-alpine` (non-root `10001`) | `640m` | `0.75` | Internal `3000` | `proxy_net` | `http://127.0.0.1:3000/api/health` |
| `lucabrasi-backend` | `eclipse-temurin:21-jre-alpine` (`10001`) | `1024m` | `1.25` | Internal `8080` | `proxy_net`, `db_net` | `http://127.0.0.1:8080/actuator/health/readiness` |
| `lucabrasi-postgres` | `postgres:16-alpine` | `640m` | `0.75` | Internal `5432` | `db_net` (internal only) | `pg_isready -U lucabrasi -d lucabrasi` |
| **Total Container Caps** | | **2,432m (2.38 GiB)** | | **Only 80/443 public** | | |
| **Linux OS + Page Cache** | Ubuntu 24.04 LTS | **~1.62 GiB free** (+ 2 GiB swap cushion) | | | | |

## 2. Runtime Tuning

- **Spring Boot JVM (`Dockerfile` & Compose):**  
  `JAVA_TOOL_OPTIONS="-Xms128m -Xmx512m -XX:+UseSerialGC -XX:MaxMetaspaceSize=192m -XX:+ExitOnOutOfMemoryError"`  
  Uses `SerialGC` for minimal GC memory overhead on 2 vCPU, capped metaspace, and clean exit-on-OOM so Docker immediately restarts a wedged JVM.
- **HikariCP (`application.yml`):**  
  `maximum-pool-size: 10`, `minimum-idle: 2`, `idle-timeout: 300000`, `max-lifetime: 1800000`, `connection-timeout: 15000`.
- **PostgreSQL 16 (`docker-compose.vm.yml`):**  
  `shared_buffers=128MB`, `effective_cache_size=512MB`, `work_mem=4MB`, `maintenance_work_mem=64MB`, `max_connections=40`, `checkpoint_completion_target=0.9`, `log_min_duration_statement=500`.
- **Next.js 16 Standalone (`F:\projects\LUCABRASI\Dockerfile`):**  
  `NODE_OPTIONS="--max-old-space-size=384"`, `INTERNAL_API_BASE_URL=http://backend:8080`, `NEXT_PUBLIC_API_BASE_URL=""` (same-origin via Caddy).
- **Log Rotation:** Both Docker daemon (`/etc/docker/daemon.json`) and Compose enforce `json-file` with `max-size: 10m`, `max-file: 3` per container; Caddy rotates access logs at `10 MiB × 5 files`.

## 3. Single-Domain Routing (`deploy/Caddyfile`)

| URL Path | Upstream Target | Caching & Security Policy |
|---|---|---|
| `/api/v1/*` | `backend:8080` | `2MB` body cap; `no-store` on orders/payments/coupons/enquiries |
| `/admin`, `/admin/*` | `backend:8080` | `Cache-Control: no-store, private`; `30MB` upload limit on `/admin/products/*/media` |
| `/media/*` | `backend:8080` | `X-Content-Type-Options: nosniff`; 30-day public cache |
| `/media/database-backups*`, `/swagger-ui*`, `/v3/api-docs*` | Blocked at Caddy (`404`) | Defense-in-depth (also disabled in Spring `prod` profile) |
| `/actuator/health*` | `backend:8080` | Public minimal `{"status":"UP"}` only (`show-details: never`) |
| `/*` (Storefront, Product SSR, OG images, Checkout) | `storefront:3000` | `no-store` on `/checkout*`; HSTS + security headers on all responses |
