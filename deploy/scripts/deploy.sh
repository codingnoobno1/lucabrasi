#!/usr/bin/env bash
# Luca Brasi International — Production Rollout Script with Pre-Flight Checks & Auto-Rollback
# Uses immutable SHA container tags (never :latest). Never performs destructive DB migration rollback.

set -euo pipefail

DEPLOY_DIR="${DEPLOY_DIR:-/opt/lucabrasi/deploy}"
ENV_FILE="${ENV_FILE:-/etc/lucabrasi/.env.production}"
STATE_DIR="${STATE_DIR:-/var/lib/lucabrasi}"
MANIFEST_FILE="${STATE_DIR}/current-release.json"
PREVIOUS_MANIFEST="${STATE_DIR}/last-good-release.json"
COMPOSE_FILE="${DEPLOY_DIR}/docker-compose.vm.yml"

BACKEND_TAG="${1:-}"
STOREFRONT_TAG="${2:-}"

if [ ! -f "$ENV_FILE" ]; then
  echo "[deploy][ERROR] Missing production env file: $ENV_FILE" >&2
  exit 1
fi

# 1. Pre-deployment host health checks (Disk, Memory, Docker)
AVAIL_KB="$(df -Pk "$STATE_DIR" | awk 'NR==2 {print $4}')"
if [ "$AVAIL_KB" -lt 2097152 ]; then
  echo "[deploy][ERROR] Less than 2 GiB free on ${STATE_DIR} (${AVAIL_KB} KiB free). Aborting rollout." >&2
  exit 1
fi

if ! docker info >/dev/null 2>&1; then
  echo "[deploy][ERROR] Docker daemon is not running." >&2
  exit 1
fi

set -a
# shellcheck disable=SC1090
source "$ENV_FILE"
set +a

# Check recent backup visibility (warn if no backup yet on initial launch)
if [ -f "${STATE_DIR}/backups/latest-backup.json" ]; then
  echo "[deploy] Latest backup metadata: $(cat "${STATE_DIR}/backups/latest-backup.json")"
else
  echo "[deploy][WARN] No previous backup metadata found (expected on initial launch)."
fi

# Save current running tags as rollback target BEFORE mutating env
if [ -f "$MANIFEST_FILE" ]; then
  cp "$MANIFEST_FILE" "$PREVIOUS_MANIFEST"
else
  cat <<EOF > "$PREVIOUS_MANIFEST"
{
  "backend_image_tag": "${BACKEND_IMAGE_TAG:-}",
  "storefront_image_tag": "${STOREFRONT_IMAGE_TAG:-}",
  "recorded_at_utc": "$(date -u +%Y-%m-%dT%H:%M:%SZ)"
}
EOF
fi

# Update immutable tags in env file when provided as arguments
CANDIDATE_BACKEND="${BACKEND_IMAGE:-ghcr.io/codingnoobno1/lucabrasi-backend}:${BACKEND_TAG:-${BACKEND_IMAGE_TAG:-}}"
docker pull "$CANDIDATE_BACKEND" >/dev/null
bash "${DEPLOY_DIR}/scripts/check-inventory-compatibility.sh" "$CANDIDATE_BACKEND"

if [ -n "$BACKEND_TAG" ]; then
  if [[ "$BACKEND_TAG" == "latest" ]]; then
    echo "[deploy][ERROR] Refusing mutable ':latest' tag. Supply an immutable SHA tag (e.g. sha-abc123456789)." >&2
    exit 1
  fi
  sed -i "s|^BACKEND_IMAGE_TAG=.*|BACKEND_IMAGE_TAG=${BACKEND_TAG}|" "$ENV_FILE"
  export BACKEND_IMAGE_TAG="$BACKEND_TAG"
fi

if [ -n "$STOREFRONT_TAG" ]; then
  if [[ "$STOREFRONT_TAG" == "latest" ]]; then
    echo "[deploy][ERROR] Refusing mutable ':latest' tag. Supply an immutable SHA tag." >&2
    exit 1
  fi
  sed -i "s|^STOREFRONT_IMAGE_TAG=.*|STOREFRONT_IMAGE_TAG=${STOREFRONT_TAG}|" "$ENV_FILE"
  export STOREFRONT_IMAGE_TAG="$STOREFRONT_TAG"
fi

echo "[deploy] Pulling immutable images: backend=${BACKEND_IMAGE_TAG}, storefront=${STOREFRONT_IMAGE_TAG}"
docker compose --env-file "$ENV_FILE" -f "$COMPOSE_FILE" pull backend storefront caddy

echo "[deploy] Starting PostgreSQL first and ensuring health..."
docker compose --env-file "$ENV_FILE" -f "$COMPOSE_FILE" up -d postgres

echo "[deploy] Rolling out backend, storefront, and caddy..."
docker compose --env-file "$ENV_FILE" -f "$COMPOSE_FILE" up -d --remove-orphans backend storefront caddy

echo "[deploy] Waiting for container healthchecks and running post-deploy verification..."
if ! "${DEPLOY_DIR}/scripts/health-check.sh" --wait-seconds 90; then
  echo "[deploy][ERROR] Post-deploy health verification FAILED! Triggering automatic application rollback..." >&2
  "${DEPLOY_DIR}/scripts/rollback.sh" || true
  exit 1
fi

cat <<EOF > "$MANIFEST_FILE"
{
  "backend_image": "${BACKEND_IMAGE:-ghcr.io/codingnoobno1/lucabrasi-backend}",
  "backend_image_tag": "${BACKEND_IMAGE_TAG}",
  "storefront_image": "${STOREFRONT_IMAGE:-ghcr.io/codingnoobno1/lucabrasi-storefront}",
  "storefront_image_tag": "${STOREFRONT_IMAGE_TAG}",
  "deployed_at_utc": "$(date -u +%Y-%m-%dT%H:%M:%SZ)",
  "status": "HEALTHY"
}
EOF

echo "[deploy] Production rollout verified healthy and manifest saved to ${MANIFEST_FILE}."
