#!/usr/bin/env bash
set -euo pipefail

BACKUP_DIR="/var/lib/lucabrasi/backups"
mkdir -p "$BACKUP_DIR"
STAMP="$(date -u +%Y%m%d-%H%M%S)"
OUT="$BACKUP_DIR/lucabrasi-$STAMP.sql.gz"

docker compose -f /opt/lucabrasi/deploy/docker-compose.vm.yml exec -T postgres \
  pg_dump -U "${DB_USERNAME:-lucabrasi}" lucabrasi | gzip > "$OUT"

# Keep last 14 daily backups on VM disk
find "$BACKUP_DIR" -name 'lucabrasi-*.sql.gz' -type f -mtime +14 -delete
echo "[backup] Wrote $OUT"
