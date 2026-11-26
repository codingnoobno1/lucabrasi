#!/usr/bin/env bash
# Luca Brasi International — Idempotent Local VM Media -> Azure Blob Storage Migration Utility
# Features: --dry-run, Managed Identity auth, resumable manifest, size verification, preserves original files.

set -euo pipefail

ENV_FILE="${ENV_FILE:-/etc/lucabrasi/.env.production}"
SOURCE_DIR="${SOURCE_DIR:-/var/lib/lucabrasi/uploads}"
MANIFEST_OUT="${MANIFEST_OUT:-/var/lib/lucabrasi/media-migration-manifest.json}"
DRY_RUN="false"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --dry-run) DRY_RUN="true"; shift ;;
    --source) SOURCE_DIR="$2"; shift 2 ;;
    --manifest) MANIFEST_OUT="$2"; shift 2 ;;
    *) echo "Unknown arg: $1"; exit 1 ;;
  esac
done

if [ -f "$ENV_FILE" ]; then
  set -a
  # shellcheck disable=SC1090
  source "$ENV_FILE"
  set +a
fi

STORAGE_ACCOUNT="${AZURE_STORAGE_ACCOUNT_NAME:?Set AZURE_STORAGE_ACCOUNT_NAME in env}"
IMG_CONTAINER="${AZURE_STORAGE_CONTAINER_IMAGES:-product-images}"
VID_CONTAINER="${AZURE_STORAGE_CONTAINER_VIDEOS:-product-videos}"

if [ ! -d "$SOURCE_DIR" ]; then
  echo "[migrate-media] Source directory does not exist: $SOURCE_DIR"
  exit 0
fi

if [ "$DRY_RUN" != "true" ]; then
  az login --identity --only-show-errors >/dev/null
fi

MIGRATED=0
SKIPPED=0
FAILED=0
RECORDS=()

while IFS= read -r -d '' file; do
  rel="${file#${SOURCE_DIR}/}"
  ext="${file##*.}"
  ext_lower="$(echo "$ext" | tr '[:upper:]' '[:lower:]')"

  case "$ext_lower" in
    jpg|jpeg) ctype="image/jpeg"; container="$IMG_CONTAINER" ;;
    png)      ctype="image/png"; container="$IMG_CONTAINER" ;;
    webp)     ctype="image/webp"; container="$IMG_CONTAINER" ;;
    avif)     ctype="image/avif"; container="$IMG_CONTAINER" ;;
    mp4)      ctype="video/mp4"; container="$VID_CONTAINER" ;;
    webm)     ctype="video/webm"; container="$VID_CONTAINER" ;;
    *) echo "[migrate-media][skip] Unsupported extension: $rel"; SKIPPED=$((SKIPPED + 1)); continue ;;
  esac

  size_bytes="$(stat -c%s "$file")"
  sha256="$(sha256sum "$file" | awk '{print $1}')"
  blob_name="$rel"

  if [ "$DRY_RUN" = "true" ]; then
    echo "[dry-run] Would upload ${file} -> ${STORAGE_ACCOUNT}/${container}/${blob_name} (${ctype}, ${size_bytes} bytes)"
    MIGRATED=$((MIGRATED + 1))
    continue
  fi

  exists="$(az storage blob exists --account-name "$STORAGE_ACCOUNT" --container-name "$container" --name "$blob_name" --auth-mode login --query exists -o tsv 2>/dev/null || echo false)"
  if [ "$exists" = "true" ]; then
    remote_size="$(az storage blob show --account-name "$STORAGE_ACCOUNT" --container-name "$container" --name "$blob_name" --auth-mode login --query properties.contentLength -o tsv)"
    if [ "$remote_size" = "$size_bytes" ]; then
      echo "[migrate-media][skip-existing] ${container}/${blob_name} already matches (${size_bytes} bytes)"
      SKIPPED=$((SKIPPED + 1))
      continue
    fi
  fi

  if az storage blob upload \
      --account-name "$STORAGE_ACCOUNT" \
      --container-name "$container" \
      --name "$blob_name" \
      --file "$file" \
      --content-type "$ctype" \
      --content-cache-control "public, max-age=2592000, immutable" \
      --auth-mode login \
      --overwrite \
      --only-show-errors >/dev/null; then
    echo "[migrate-media][ok] Uploaded ${container}/${blob_name} (${size_bytes} bytes)"
    MIGRATED=$((MIGRATED + 1))
    RECORDS+=("{\"blob\":\"${container}/${blob_name}\",\"size\":${size_bytes},\"sha256\":\"${sha256}\"}")
  else
    echo "[migrate-media][ERROR] Failed to upload ${file}" >&2
    FAILED=$((FAILED + 1))
  fi
done < <(find "$SOURCE_DIR" -type f -print0)

cat <<EOF > "$MANIFEST_OUT"
{
  "migrated_at_utc": "$(date -u +%Y-%m-%dT%H:%M:%SZ)",
  "dry_run": ${DRY_RUN},
  "storage_account": "${STORAGE_ACCOUNT}",
  "source_dir": "${SOURCE_DIR}",
  "migrated_count": ${MIGRATED},
  "skipped_count": ${SKIPPED},
  "failed_count": ${FAILED},
  "items": [$(IFS=,; echo "${RECORDS[*]}")]
}
EOF

echo "[migrate-media] Done. migrated=${MIGRATED}, skipped=${SKIPPED}, failed=${FAILED}. Original local files preserved."
[ "$FAILED" -eq 0 ]
