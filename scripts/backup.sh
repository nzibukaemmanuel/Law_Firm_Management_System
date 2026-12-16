#!/usr/bin/env sh
# Backs up the database and the private document store. Run from the repo root on the Docker host.
# Usage: scripts/backup.sh [output-dir]   (needs .env.prod)  - copy the result OFF the server and encrypt it at rest.
set -eu
export MSYS_NO_PATHCONV=1   # Git Bash on Windows would otherwise rewrite container paths like /app/data
OUT="${1:-./backups}"; STAMP="$(date -u +%Y%m%dT%H%M%SZ)"; mkdir -p "$OUT"
set -a; . ./.env.prod; set +a
COMPOSE="docker compose -f docker-compose.prod.yml --env-file .env.prod"
$COMPOSE exec -T postgres pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" --format=custom > "$OUT/db-$STAMP.dump"
$COMPOSE exec -T backend tar -C /app/data -cf - documents > "$OUT/documents-$STAMP.tar"
( cd "$OUT" && sha256sum "db-$STAMP.dump" "documents-$STAMP.tar" > "checksums-$STAMP.txt" )
# tell the system a backup succeeded, so System status can warn when they stop (never fails the backup)
DB_BYTES="$(wc -c < "$OUT/db-$STAMP.dump" | tr -d ' ')"; DOC_BYTES="$(wc -c < "$OUT/documents-$STAMP.tar" | tr -d ' ')"
$COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -q -c "insert into backup_log (db_bytes, docs_bytes, note) values ($DB_BYTES, $DOC_BYTES, '$STAMP')" >/dev/null \
  || echo "Warning: the backup was made but could not be recorded in System status."
echo "Backup written to $OUT ($STAMP)"
