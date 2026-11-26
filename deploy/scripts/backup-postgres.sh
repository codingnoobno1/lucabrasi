#!/usr/bin/env bash
# Luca Brasi International — Automated PostgreSQL 16 Backup to Private Azure Blob Storage
# Retention: 7 daily (local & daily/), 4 weekly (Sundays -> weekly/), 3 monthly (1st -> monthly/)
# Authentication: Azure VM SystemAssigned Managed Identity (ZERO storage account keys!)

set -euo pipefail

ENV_FILE="${ENV_FILE:-/etc/lucabrasi/.env.production}"
BACKUP_ROOT="${BACKUP_ROOT:-/var/lib/lucabrasi/backups}"
CONTAINER="${AZURE_BACKUP_CONTAINER:-database-backups}"
PG_CONTAINER="${PG_CONTAINER:-lucabrasi-postgres}"

if [ -f "$ENV_FILE" ]; then
  set -a
  # shellcheck disable=SC1090
  source "$ENV_FILE"
  set +a
fi

DB_NAME="${DB_NAME:-lucabrasi}"
DB_USERNAME="${DB_USERNAME:-lucabrasi}"
STORAGE_ACCOUNT="${AZURE_STORAGE_ACCOUNT_NAME:-}"

TIMESTAMP="$(date -u +%Y%m%dT%H%M%SZ)"
DAY_OF_WEEK="$(date -u +%u)"   # 7 = Sunday
DAY_OF_MONTH="$(date -u +%d)"  # 01 = First of month

mkdir -p "$BACKUP_ROOT"
DUMP_FILE="${BACKUP_ROOT}/${DB_NAME}_${TIMESTAMP}.dump"
SHA_FILE="${DUMP_FILE}.sha256"
META_FILE="${DUMP_FILE}.meta.json"

echo "[backup] Starting pg_dump (custom format -Fc) for database '${DB_NAME}' at ${TIMESTAMP}..."
docker exec -i "$PG_CONTAINER" pg_dump -U "$DB_USERNAME" -d "$DB_NAME" -Fc --no-owner --no-privileges > "$DUMP_FILE"

if [ ! -s "$DUMP_FILE" ]; then
  echo "[backup][ERROR] Dump file is empty: $DUMP_FILE" >&2
  rm -f "$DUMP_FILE"
  exit 1
fi

SIZE_BYTES="$(stat -c%s "$DUMP_FILE")"
SHA256="$(sha256sum "$DUMP_FILE" | awk '{print $1}')"
echo "${SHA256}  $(basename "$DUMP_FILE")" > "$SHA_FILE"

# Quick integrity check of the custom archive TOC before uploading
docker exec -i "$PG_CONTAINER" pg_restore --list < "$DUMP_FILE" >/dev/null

UPLOADED_BLOBS=()
if [ -n "$STORAGE_ACCOUNT" ] && command -v az >/dev/null 2>&1; then
  echo "[backup] Authenticating via Azure VM Managed Identity..."
  az login --identity --only-show-errors >/dev/null

  upload_and_verify() {
    local prefix="$1"
    local blob_name="${prefix}/$(basename "$DUMP_FILE")"
    local sha_blob="${prefix}/$(basename "$SHA_FILE")"

    az storage blob upload \
      --account-name "$STORAGE_ACCOUNT" \
      --container-name "$CONTAINER" \
      --name "$blob_name" \
      --file "$DUMP_FILE" \
      --auth-mode login \
      --overwrite \
      --only-show-errors >/dev/null

    az storage blob upload \
      --account-name "$STORAGE_ACCOUNT" \
      --container-name "$CONTAINER" \
      --name "$sha_blob" \
      --file "$SHA_FILE" \
      --auth-mode login \
      --overwrite \
      --only-show-errors >/dev/null

    local remote_size
    remote_size="$(az storage blob show \
      --account-name "$STORAGE_ACCOUNT" \
      --container-name "$CONTAINER" \
      --name "$blob_name" \
      --auth-mode login \
      --query properties.contentLength -o tsv)"

    if [ "$remote_size" != "$SIZE_BYTES" ]; then
      echo "[backup][ERROR] Remote blob size mismatch for ${blob_name}: expected ${SIZE_BYTES}, got ${remote_size}" >&2
      exit 1
    fi
    UPLOADED_BLOBS+=("${CONTAINER}/${blob_name}")
    echo "[backup] Verified upload: ${STORAGE_ACCOUNT}/${CONTAINER}/${blob_name} (${remote_size} bytes)"
  }

  upload_and_verify "daily"
  if [ "$DAY_OF_WEEK" = "7" ]; then
    upload_and_verify "weekly"
  fi
  if [ "$DAY_OF_MONTH" = "01" ]; then
    upload_and_verify "monthly"
  fi

  # Prune local backups older than 7 days ONLY after verified Azure Blob upload
  find "$BACKUP_ROOT" -type f \( -name '*.dump' -o -name '*.sha256' -o -name '*.meta.json' \) -mtime +7 -delete
else
  echo "[backup][WARN] AZURE_STORAGE_ACCOUNT_NAME not set or az CLI unavailable; retaining local dump in ${BACKUP_ROOT}"
fi

cat <<EOF > "$META_FILE"
{
  "timestamp_utc": "${TIMESTAMP}",
  "database": "${DB_NAME}",
  "file": "$(basename "$DUMP_FILE")",
  "size_bytes": ${SIZE_BYTES},
  "sha256": "${SHA256}",
  "storage_account": "${STORAGE_ACCOUNT}",
  "uploaded_blobs": [$(printf '"%s",' "${UPLOADED_BLOBS[@]}" | sed 's/,$//')]
}
EOF

cp "$META_FILE" "${BACKUP_ROOT}/latest-backup.json"
echo "[backup] Completed successfully: ${DUMP_FILE} (${SIZE_BYTES} bytes, sha256=${SHA256})"
