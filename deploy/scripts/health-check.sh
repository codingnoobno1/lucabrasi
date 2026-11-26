#!/usr/bin/env bash
# Luca Brasi International — End-to-End Stack Health Verification Script

set -euo pipefail

WAIT_SECONDS=30
if [[ "${1:-}" == "--wait-seconds" ]] && [[ -n "${2:-}" ]]; then
  WAIT_SECONDS="$2"
fi

DEADLINE=$((SECONDS + WAIT_SECONDS))

check_container_healthy() {
  local name="$1"
  local status
  status="$(docker inspect -f '{{.State.Health.Status}}' "$name" 2>/dev/null || echo "missing")"
  [[ "$status" == "healthy" ]]
}

echo "[health] Waiting up to ${WAIT_SECONDS}s for postgres, backend, storefront, and caddy..."
while [ "$SECONDS" -lt "$DEADLINE" ]; do
  if check_container_healthy lucabrasi-postgres \
     && check_container_healthy lucabrasi-backend \
     && check_container_healthy lucabrasi-storefront \
     && check_container_healthy lucabrasi-caddy; then
    break
  fi
  sleep 3
done

for svc in lucabrasi-postgres lucabrasi-backend lucabrasi-storefront lucabrasi-caddy; do
  st="$(docker inspect -f '{{.State.Health.Status}}' "$svc" 2>/dev/null || echo "missing")"
  echo "[health] ${svc}: ${st}"
  if [ "$st" != "healthy" ]; then
    echo "[health][ERROR] Container ${svc} is not healthy (${st}). Recent logs:" >&2
    docker logs --tail 40 "$svc" >&2 || true
    exit 1
  fi
done

echo "[health] Verifying backend readiness & storefront API from inside container..."
docker exec lucabrasi-backend wget -qO- http://127.0.0.1:8080/actuator/health/readiness | grep -q '"UP"'
docker exec lucabrasi-backend wget -qO- http://127.0.0.1:8080/api/v1/health | grep -q '"UP"'
docker exec lucabrasi-backend wget -qO- http://127.0.0.1:8080/api/v1/products | grep -q 'bravura-oxford-oxblood'
docker exec lucabrasi-backend wget -qO- http://127.0.0.1:8080/admin/login | grep -qi 'Luca Brasi'

echo "[health] Verifying Next.js storefront health & homepage render..."
docker exec lucabrasi-storefront wget -qO- http://127.0.0.1:3000/api/health | grep -q '"UP"'
docker exec lucabrasi-storefront wget -qO- http://127.0.0.1:3000/ | grep -qi 'Luca Brasi'

echo "[health] Verifying PostgreSQL is NOT exposed on host public interfaces..."
if ss -tln 2>/dev/null | grep -q ':5432 '; then
  echo "[health][ERROR] PostgreSQL port 5432 appears bound on host interface!" >&2
  exit 1
fi

echo "[health] ALL health checks PASSED."
