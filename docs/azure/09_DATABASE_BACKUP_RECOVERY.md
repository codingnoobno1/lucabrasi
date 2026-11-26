# 09 — PostgreSQL 16 Backup, Retention & Disaster Recovery Runbook

## 1. Recovery Objectives

- **RPO (Recovery Point Objective):** `<= 24 hours` (daily automated 02:30 UTC / 08:00 IST backup; on-demand manual snapshot before every major release).
- **RTO (Recovery Time Objective):** `<= 30 minutes` (same-VM restore from Azure Blob Storage) or `<= 60 minutes` (fresh VM rebuild via Terraform + data disk attach or Blob restore).

## 2. Automated Backup Pipeline (`deploy/scripts/backup-postgres.sh`)

Scheduled daily at `02:30 UTC` via `/etc/cron.d/lucabrasi-backup`:
1. Runs logical custom-format archive dump inside `lucabrasi-postgres`:  
   `pg_dump -U lucabrasi -d lucabrasi -Fc --no-owner --no-privileges`
2. Validates archive table of contents (`pg_restore --list`) and writes `.sha256` checksum.
3. Authenticates via **Azure VM Managed Identity** (`az login --identity`) — zero storage keys.
4. Uploads dump + `.sha256` to the **strictly private** `database-backups` container:
   - Every day → `daily/`
   - Sundays → `weekly/`
   - 1st of month → `monthly/`
5. Verifies uploaded blob `contentLength` equals local file size byte-for-byte.
6. Writes `/var/lib/lucabrasi/backups/latest-backup.json` and prunes local files older than 7 days **only after** Azure upload verification succeeds.
7. Azure Blob Lifecycle Policy (`infra/terraform/storage.tf`) automatically expires `daily/` after 14 days, `weekly/` after 35 days, and `monthly/` after 100 days.

## 3. Non-Destructive Restore Drill (`deploy/scripts/restore-postgres.sh`)

**Monthly DR Test (Safe — never touches live `lucabrasi` database):**
```bash
# List recent backups in Azure Blob
az login --identity
az storage blob list --account-name "$AZURE_STORAGE_ACCOUNT_NAME" \
  --container-name database-backups --prefix daily/ --auth-mode login -o table

# Restore into isolated scratch DB lucabrasi_restore_test & validate row counts
/opt/lucabrasi/deploy/scripts/restore-postgres.sh --blob daily/lucabrasi_<TIMESTAMP>.dump
```

## 4. Emergency Live Production Restore Procedure

1. Stop `backend` and `storefront` containers so no writes occur during restore:
   ```bash
   docker compose --env-file /etc/lucabrasi/.env.production -f /opt/lucabrasi/deploy/docker-compose.vm.yml stop backend storefront
   ```
2. Take an emergency safety copy of current `/var/lib/lucabrasi/pgdata` (or pre-restore dump).
3. Run guarded live restore (requires explicit `--confirm-live-overwrite`):
   ```bash
   /opt/lucabrasi/deploy/scripts/restore-postgres.sh \
     --blob daily/lucabrasi_<TIMESTAMP>.dump \
     --target-db lucabrasi \
     --confirm-live-overwrite
   ```
4. Start `backend` and `storefront`, run `/opt/lucabrasi/deploy/scripts/health-check.sh`, and inspect recent orders/webhooks against Razorpay Dashboard.
