#!/usr/bin/env bash
set -euo pipefail
MODE="${1:?Use on or off}"
[[ "$MODE" == on || "$MODE" == off ]] || exit 2
CADDY_FILE="${CADDY_FILE:-/opt/lucabrasi/deploy/Caddyfile}"
CADDY_CONTAINER="${CADDY_CONTAINER:-lucabrasi-caddy}"
python3 - "$CADDY_FILE" "$MODE" <<'PY'
from pathlib import Path
import re,sys
p=Path(sys.argv[1]);s=p.read_text()
s=re.sub(r'    # BEGIN CHECKOUT MAINTENANCE\n.*?    # END CHECKOUT MAINTENANCE\n','',s,flags=re.S)
if sys.argv[2]=='on':
    block='''    # BEGIN CHECKOUT MAINTENANCE
    @checkout_maintenance {
        method POST
        path /api/v1/orders /api/v1/customer/orders /api/payments/create-order
    }
    handle @checkout_maintenance {
        header Content-Type application/json
        respond "{\\"error\\":\\"Checkout is being updated. Please retry shortly.\\"}" 503
    }
    # END CHECKOUT MAINTENANCE
'''
    marker=next((line for line in s.splitlines(keepends=True) if line in ('{$DOMAIN_NAME} {\n',':8080 {\n')),None)
    if marker is None: raise SystemExit('Unrecognized Caddy site block; no file changed')
    s=s.replace(marker,marker+block,1)
p.write_text(s)
PY
HOST_CONFIG_SHA="$(sha256sum "$CADDY_FILE" | awk '{print $1}')"
CONTAINER_CONFIG_SHA="$(docker exec "$CADDY_CONTAINER" sha256sum /etc/caddy/Caddyfile | awk '{print $1}')"
if [[ "$HOST_CONFIG_SHA" != "$CONTAINER_CONFIG_SHA" ]]; then
  echo 'Caddy is reading a stale bind mount. Recreate the proxy container, then retry; checkout pause has not been verified.' >&2
  exit 1
fi
docker exec "$CADDY_CONTAINER" caddy validate --config /etc/caddy/Caddyfile >/dev/null
docker exec "$CADDY_CONTAINER" caddy reload --config /etc/caddy/Caddyfile >/dev/null
echo "Checkout maintenance: $MODE"
