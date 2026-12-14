#!/usr/bin/env sh
# Restores a backup into the running prod stack. DESTRUCTIVE: replaces the database contents and documents.
# Usage: scripts/restore.sh <db-dump> <documents-tar>
set -eu
export MSYS_NO_PATHCONV=1   # Git Bash on Windows would otherwise rewrite container paths like /app/data
[ $# -eq 2 ] || { echo "usage: $0 <db-dump> <documents-tar>"; exit 2; }
set -a; . ./.env.prod; set +a
COMPOSE="docker compose -f docker-compose.prod.yml --env-file .env.prod"
# refuse to touch anything until both files are proven readable
[ -s "$1" ] && [ -s "$2" ] || { echo "backup files are missing or empty"; exit 1; }
tar -tf "$2" >/dev/null || { echo "documents archive is not a valid tar"; exit 1; }
CK="$(dirname "$1")/checksums-$(basename "$1" | sed "s/^db-//; s/\.dump$//").txt"
[ -f "$CK" ] && (cd "$(dirname "$1")" && sha256sum -c "$(basename "$CK")") || echo "warning: no checksum file checked"
printf 'This replaces ALL data in %s. Type RESTORE to continue: ' "$POSTGRES_DB"; read -r ans; [ "$ans" = "RESTORE" ] || exit 1
$COMPOSE stop backend web
$COMPOSE exec -T postgres psql -U "$POSTGRES_USER" -d postgres -c "DROP DATABASE IF EXISTS $POSTGRES_DB WITH (FORCE)" -c "CREATE DATABASE $POSTGRES_DB OWNER $POSTGRES_USER"
$COMPOSE exec -T postgres pg_restore -U "$POSTGRES_USER" -d "$POSTGRES_DB" --no-owner < "$1"
$COMPOSE run --rm --no-deps -T --entrypoint sh backend -c "rm -rf /app/data/documents/* && tar -C /app/data -xf -" < "$2"
$COMPOSE up -d
echo "Restore complete. Run scripts/verify-stack.sh and check a few records."
