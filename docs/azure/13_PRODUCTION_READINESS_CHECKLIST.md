# 13 — Production Readiness & Go-Live Checklist

Every item uses strict engineering statuses: `Implemented`, `Tested`, `Verified`, `Pending`, `Blocked`, `Failed`.

| Category | Check Item | Status | Evidence / Action Needed |
|---|---|---|---|
| **Cost & Discovery** | Live Azure subscription & regional quota check (`centralindia`, `southindia`, `westindia`) | `Verified` | `reports/azure-vm-candidates.json` (65 vCPUs avail) |
| **Cost & Discovery** | Live INR pricing incl. 18% GST (`<= ₹3,500/mo`, non-Spot, `>= 2 vCPU / 4 GiB`) | `Verified` | `Standard_B2als_v2` = ₹3,151.40/mo (`unknown_cost_items: []`) |
| **Cost & Discovery** | Azure Consumption Budget alerts (`50%`, `75%`, `90%`, `100%`) configured in IaC | `Implemented` | `infra/terraform/budget.tf` (`Pending` apply) |
| **Backend Code** | Spring Boot 3.4.3 + Flyway V1–V3 + Azure Blob SDK + Magic-Byte validation + TOTP + Rate-Limit | `Tested` | `mvn -B test package`: 5/5 tests PASS, JAR built |
| **Backend Code** | Production profile locks down Swagger, Actuator details, secure cookies, fail-fast admin password | `Implemented` | `application-prod.yml`, `AdminBootstrapRunner.java` |
| **Frontend Code** | Next.js 16 strict production backend guard, same-origin Caddy support, checkout idempotencyKey, `/api/health` | `Tested` | `npm run check`: 0 lint warnings, 0 TS errors, 24/24 build PASS |
| **Containerization** | Multi-stage non-root Dockerfiles (Backend + Frontend) + 4-service Compose + Caddyfile | `Implemented` | Local `docker` binary not installed (`Blocked` locally; validated in GitHub Actions) |
| **Infrastructure IaC** | Modular Terraform (`main`, `storage`, `identity`, `budget`, `variables`, `outputs`, `cloud-init`) | `Implemented` | Local `terraform` binary not installed (`Blocked` locally; validated in GitHub Actions) |
| **CI/CD** | Immutable SHA GHCR build, Trivy scan, release manifests, OIDC deploy, auto-rollback | `Implemented` | `.github/workflows/ci-and-deploy.yml` & `build-container.yml` |
| **Backup & DR** | Automated `pg_dump -Fc` -> Private Azure Blob (`daily/weekly/monthly`) + isolated restore script | `Implemented` | `backup-postgres.sh`, `restore-postgres.sh` (`Pending` live VM test) |
| **Cloud Provisioning** | `terraform apply` on `rg-lucabrasi-prod` | `Pending` | **STOPPED pending explicit user approval** |
| **DNS & TLS** | Cloudflare DNS A-records + Caddy Let's Encrypt HTTPS certificate | `Pending` | Post-provisioning Step 3 |
| **Payments** | Razorpay Live Keys + Live Webhook registration + ₹1 test transaction & refund | `Pending` | Post-provisioning Step 4 |
| **Performance** | k6 load tests (`smoke`, `small`, `normal`, `promo`, `stress`) | `Pending` | `load-tests/k6-storefront.js` ready for live target |
| **Final Sign-off** | `verify-deployment.ps1` passes 10/10 HTTPS & security header checks | `Pending` | Post-provisioning Step 5 |
