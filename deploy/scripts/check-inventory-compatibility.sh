#!/usr/bin/env bash
# V12 inventory must never be served by an older backend that ignores variant reservations.
set -euo pipefail
IMAGE="${1:?Supply the candidate backend image}"
ENV_FILE="${ENV_FILE:-/etc/lucabrasi/.env.production}"
if [ -f "$ENV_FILE" ]; then set -a; source "$ENV_FILE"; set +a; fi
if ! docker inspect "${PG_CONTAINER:-lucabrasi-postgres}" >/dev/null 2>&1; then exit 0; fi
HAS_VARIANTS="$(docker exec "${PG_CONTAINER:-lucabrasi-postgres}" psql -U "${DB_USERNAME:-lucabrasi}" -d "${DB_NAME:-lucabrasi}" -Atc "SELECT to_regclass('public.product_variants') IS NOT NULL")"
if [ "$HAS_VARIANTS" != t ]; then exit 0; fi
if ! docker run --rm --network none --memory=64m --entrypoint sh "$IMAGE" -c "unzip -l /app/app.jar | grep -F 'com/lucabrasi/backend/inventory/InventoryService.class' >/dev/null"; then
  echo '[inventory][ERROR] Refusing an inventory-incompatible backend. Use a V12-compatible release; do not downgrade or restore live data automatically.' >&2
  exit 1
fi
