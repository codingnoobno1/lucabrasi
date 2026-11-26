# 08 — Automated CI/CD & Safe Rollout Pipeline

## 1. Pipeline Overview (Zero Paid Registry Costs)

Container images are built and hosted on **GitHub Container Registry (`ghcr.io`)**, avoiding Azure Container Registry fees (~₹420/month saved). Both repositories enforce immutable `sha-<12>` tags — **mutable `:latest` tags are forbidden in production**.

### Backend Workflow (`.github/workflows/ci-and-deploy.yml`)
1. **`test-and-package`**: Java 21 (Temurin) + Maven dependency cache → `mvn -B test package` (executes Flyway V1–V3 + 5 integration tests).
2. **`terraform-validate`**: Terraform `1.9.8` → `terraform fmt -check -recursive`, `terraform init -backend=false`, `terraform validate`.
3. **`shell-lint`**: `bash -n` syntax validation across all `deploy/scripts/*.sh`.
4. **`build-and-publish`** (on `main` push / dispatch):
   - Builds `linux/amd64` (or `linux/arm64` if `Standard_B2pls_v2` fallback selected) via Docker Buildx with GitHub Actions layer cache.
   - Pushes immutable `ghcr.io/<owner>/lucabrasi-backend:sha-<12>`.
   - Scans image with **Trivy** (`CRITICAL,HIGH`, ignoring unfixed CVEs).
   - Emits and uploads `backend-release-manifest-sha-<12>` JSON artifact (git SHA, image, tag, digest, timestamp).
5. **`deploy-production`** (gated by GitHub `production` environment required reviewers):
   - Authenticates to Azure via **OIDC (`azure/login@v2`)** — zero stored client secrets.
   - Invokes `/opt/lucabrasi/deploy/scripts/deploy.sh '<backend_sha_tag>' '<storefront_sha_tag>'` via `az vm run-command invoke`.

### Frontend Workflow (`F:\projects\LUCABRASI\.github\workflows/`)
- **`ci.yml`**: Node 22 + npm cache → `npm ci` (or locked install) → `npm run lint` (`--max-warnings=0`) → `npm run typecheck` → `npm run build` (standalone).
- **`build-container.yml`**: Builds & pushes immutable `ghcr.io/<owner>/lucabrasi-storefront:sha-<12>`, runs Trivy scan, uploads `storefront-release-manifest-sha-<12>`.

## 2. Rollout Safety & Automatic Rollback (`deploy.sh` & `rollback.sh`)

- **Pre-flight checks:** Verifies `>= 2 GiB` free space on `/var/lib/lucabrasi`, Docker health, and logs latest backup timestamp.
- **Manifest backup:** Copies `/var/lib/lucabrasi/current-release.json` to `/var/lib/lucabrasi/last-good-release.json` BEFORE pulling new tags.
- **Database safety:** Flyway migrations are strictly forward-only (`V1`, `V2`, `V3`, ...). On failed container healthcheck (`health-check.sh`), `deploy.sh` automatically invokes `rollback.sh` to restore the previous immutable image tags **without running any destructive database rollback**.

## 3. Required GitHub Repository Configuration (Post-Provisioning)

- **GitHub Environment `production`:** Add required manual reviewers before production rollout.
- **Repository Secrets (Backend):** `AZURE_CLIENT_ID`, `AZURE_TENANT_ID`, `AZURE_SUBSCRIPTION_ID` (Federated OIDC credential scoped only to `rg-lucabrasi-prod`).
- **Repository Variables (Backend):** `AZURE_RESOURCE_GROUP=rg-lucabrasi-prod`, `AZURE_VM_NAME=vm-lucabrasi-prod-01`.
