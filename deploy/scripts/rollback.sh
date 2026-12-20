#!/usr/bin/env bash
# Luca Brasi International — Safe Application Rollback Script
# Restores previous known-good immutable container tags from /var/lib/lucabrasi/last-good-release.json.
# NEVER performs destructive PostgreSQL schema rollbacks.

set -euo pipefail

DEPLOY_DIR="${DEPLOY_DIR:-/opt/lucabrasi/deploy}"
ENV_FILE="${ENV_FILE:-/etc/lucabrasi/.env.production}"
PREVIOUS_MANIFEST="${PREVIOUS_MANIFEST:-/var/lib/lucabrasi/last-good-release.json}"
COMPOSE_FILE="${DEPLOY_DIR}/docker-compose.vm.yml"

if [ ! -f "$PREVIOUS_MANIFEST" ]; then
  echo "[rollback][ERROR] No previous release manifest found at ${PREVIOUS_MANIFEST}." >&2
  exit 1
fi

PREV_BACKEND="$(jq -r '.backend_image_tag // empty' "$PREVIOUS_MANIFEST")"
PREV_STOREFRONT="$(jq -r '.storefront_image_tag // empty' "$PREVIOUS_MANIFEST")"

if [ -z "$PREV_BACKEND" ] || [ -z "$PREV_STOREFRONT" ]; then
  echo "[rollback][ERROR] Previous release manifest lacks valid immutable tags." >&2
  exit 1
fi

echo "[rollback] Restoring previous known-good tags: backend=${PREV_BACKEND}, storefront=${PREV_STOREFRONT}"
set -a
source "$ENV_FILE"
set +a
PREV_IMAGE="${BACKEND_IMAGE:-ghcr.io/codingnoobno1/lucabrasi-backend}:${PREV_BACKEND}"
docker pull "$PREV_IMAGE" >/dev/null
bash "${DEPLOY_DIR}/scripts/check-inventory-compatibility.sh" "$PREV_IMAGE"
sed -i "s|^BACKEND_IMAGE_TAG=.*|BACKEND_IMAGE_TAG=${PREV_BACKEND}|" "$ENV_FILE"
sed -i "s|^STOREFRONT_IMAGE_TAG=.*|STOREFRONT_IMAGE_TAG=${PREV_STOREFRONT}|" "$ENV_FILE"

docker compose --env-file "$ENV_FILE" -f "$COMPOSE_FILE" pull backend storefront
docker compose --env-file "$ENV_FILE" -f "$COMPOSE_FILE" up -d backend storefront caddy

echo "[rollback] Revalidating rolled-back services..."
"${DEPLOY_DIR}/scripts/health-check.sh" --wait-seconds 90
echo "[rollback] Rollback completed cleanly. Database data and logs preserved."
