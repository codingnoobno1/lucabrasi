# 10 — Load Testing Plan & Execution Results

**Execution Status:** `Pending` (No live Azure VM has been provisioned yet; per engineering truthfulness standards, **zero synthetic or fabricated performance metrics are reported here**.)

## 1. Load Test Suite Prepared

- **Script Path:** `load-tests/k6-storefront.js` (Status: `Implemented`)
- **Tool:** Grafana k6 (not installed on local Windows workstation; execute from CI runner or jump host against live staging/prod URL after provisioning).
- **Important Safety Rule:** NEVER run write-heavy or stress tests against live Razorpay payment keys. The prepared script exercises read-only storefront/catalog/health/coupon-validation endpoints cleanly.

## 2. Planned Test Scenarios & Acceptance Thresholds

| Scenario | Command (`SCENARIO=...`) | Virtual Users | Duration | Target p95 Latency | Target Error Rate | Status |
|---|---|---:|---|---:|---:|---|
| 1. Smoke Test | `SCENARIO=smoke` | 5 VUs | 1 min | < 400 ms | 0.0% | `Pending` |
| 2. Small Launch Load | `SCENARIO=small` | 20 VUs | 3 min | < 600 ms | < 0.5% | `Pending` |
| 3. Normal Storefront Load | `SCENARIO=normal` | 50 VUs | 5 min | < 900 ms | < 1.0% | `Pending` |
| 4. Promotional Burst | `SCENARIO=promo` | 100 VUs | 5 min | < 1,200 ms | < 2.0% | `Pending` |
| 5. Stress Breakpoint | `SCENARIO=stress` | 200 VUs | 5 min | Identify bottleneck | Measure degradation | `Pending` |

## 3. Execution Command (Post-Deployment)

```bash
k6 run \
  -e BASE_URL=https://lucabrasiinternational.com \
  -e SCENARIO=normal \
  --summary-export=reports/k6-normal-summary.json \
  load-tests/k6-storefront.js
```

## 4. Metrics to Record During Live Execution

During each scenario run, capture simultaneously on `vm-lucabrasi-prod-01`:
- `docker stats --no-stream` (CPU %, Memory % per container)
- `free -h` (RAM & swap utilization)
- `iostat -x 5 3` (Standard SSD I/O wait)
- PostgreSQL `pg_stat_activity` active connections & slow query log (`>= 500ms`)
- JVM heap & GC behavior (verify no OOM kills)
- Update this document and `reports/deployment-validation.json` with measured results before public campaign launches.
