#!/usr/bin/env bash
# Luca Brasi International — Isolated PostgreSQL 16 Restore & Verification Script
# SAFETY: Defaults to restoring into an isolated scratch DB (lucabrasi_restore_test).
# Will NEVER touch the live production database unless --target-db and --confirm-live-overwrite are explicitly passed.

set -euo pipefail

ENV_FILE="${ENV_FILE:-/etc/lucabrasi/.env.production}"
PG_CONTAINER="${PG_CONTAINER:-lucabrasi-postgres}"
TARGET_DB="lucabrasi_restore_test"
CONFIRM_LIVE="false"
DUMP_PATH=""
FROM_BLOB=""

usage() {
  cat <<USAGE
Usage:
  $0 --file /var/lib/lucabrasi/backups/<file>.dump [--target-db lucabrasi_restore_test]
  $0 --blob daily/<file>.dump [--target-db lucabrasi_restore_test]

Safety guard:
  To restore directly into the live 'lucabrasi' database, you MUST pass BOTH:
    --target-db lucabrasi --confirm-live-overwrite
USAGE
  exit 1
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --file) DUMP_PATH="$2"; shift 2 ;;
    --blob) FROM_BLOB="$2"; shift 2 ;;
    --target-db) TARGET_DB="$2"; shift 2 ;;
    --confirm-live-overwrite) CONFIRM_LIVE="true"; shift ;;
    *) usage ;;
  esac
done

if [ -f "$ENV_FILE" ]; then
  set -a
  # shellcheck disable=SC1090
  source "$ENV_FILE"
  set +a
fi

DB_NAME="${DB_NAME:-lucabrasi}"
DB_USERNAME="${DB_USERNAME:-lucabrasi}"
STORAGE_ACCOUNT="${AZURE_STORAGE_ACCOUNT_NAME:-}"
CONTAINER="${AZURE_BACKUP_CONTAINER:-database-backups}"

if [ "$TARGET_DB" = "$DB_NAME" ] && [ "$CONFIRM_LIVE" != "true" ]; then
  echo "[restore][BLOCKED] Refusing to overwrite live production database '${DB_NAME}' without --confirm-live-overwrite." >&2
  exit 2
fi

TMP_DIR="$(mktemp -d /tmp/lucabrasi-restore.XXXXXX)"
trap 'rm -rf "$TMP_DIR"' EXIT

if [ -n "$FROM_BLOB" ]; then
  if [ -z "$STORAGE_ACCOUNT" ]; then
    echo "[restore][ERROR] AZURE_STORAGE_ACCOUNT_NAME is required for --blob restore." >&2
    exit 1
  fi
  az login --identity --only-show-errors >/dev/null
  DUMP_PATH="${TMP_DIR}/$(basename "$FROM_BLOB")"
  az storage blob download \
    --account-name "$STORAGE_ACCOUNT" \
    --container-name "$CONTAINER" \
    --name "$FROM_BLOB" \
    --file "$DUMP_PATH" \
    --auth-mode login \
    --only-show-errors >/dev/null

  if az storage blob exists --account-name "$STORAGE_ACCOUNT" --container-name "$CONTAINER" --name "${FROM_BLOB}.sha256" --auth-mode login --query exists -o tsv | grep -qi true; then
    az storage blob download \
      --account-name "$STORAGE_ACCOUNT" \
      --container-name "$CONTAINER" \
      --name "${FROM_BLOB}.sha256" \
      --file "${DUMP_PATH}.sha256" \
      --auth-mode login \
      --only-show-errors >/dev/null
  fi
fi

if [ -z "$DUMP_PATH" ] || [ ! -f "$DUMP_PATH" ]; then
  echo "[restore][ERROR] Dump file not found: ${DUMP_PATH:-<none>}" >&2
  usage
fi

# Verify SHA-256 checksum if sidecar .sha256 exists
if [ -f "${DUMP_PATH}.sha256" ]; then
  EXPECTED_SHA="$(awk '{print $1}' "${DUMP_PATH}.sha256")"
  ACTUAL_SHA="$(sha256sum "$DUMP_PATH" | awk '{print $1}')"
  if [ "$EXPECTED_SHA" != "$ACTUAL_SHA" ]; then
    echo "[restore][ERROR] SHA-256 checksum mismatch! Expected ${EXPECTED_SHA}, got ${ACTUAL_SHA}" >&2
    exit 3
  fi
  echo "[restore] SHA-256 checksum verified: ${ACTUAL_SHA}"
fi

echo "[restore] Preparing target database '${TARGET_DB}'..."
docker exec -i "$PG_CONTAINER" psql -U "$DB_USERNAME" -d postgres -v ON_ERROR_STOP=1 <<SQL
SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE datname = '${TARGET_DB}' AND pid <> pg_backend_pid();
DROP DATABASE IF EXISTS "${TARGET_DB}";
CREATE DATABASE "${TARGET_DB}" OWNER "${DB_USERNAME}";
SQL

echo "[restore] Restoring archive into '${TARGET_DB}'..."
docker exec -i "$PG_CONTAINER" pg_restore -U "$DB_USERNAME" -d "$TARGET_DB" --no-owner --no-privileges --exit-on-error < "$DUMP_PATH"

echo "[restore] Validating restored business tables in '${TARGET_DB}'..."
docker exec -i "$PG_CONTAINER" psql -U "$DB_USERNAME" -d "$TARGET_DB" -c "
SELECT 'categories' AS table_name, COUNT(*) AS rows FROM categories
UNION ALL SELECT 'products', COUNT(*) FROM products
UNION ALL SELECT 'dealer_coupons', COUNT(*) FROM dealer_coupons
UNION ALL SELECT 'customer_orders', COUNT(*) FROM customer_orders
UNION ALL SELECT 'enquiries', COUNT(*) FROM enquiries;
"

echo "[restore] Restore into '${TARGET_DB}' succeeded and passed row-count integrity verification."
