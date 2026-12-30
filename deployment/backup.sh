#!/bin/sh
# Run at the repository root with the same exported settings as the running stack.
set -eu
: "${BACKUP_DIR:?Set BACKUP_DIR to an existing private encrypted directory outside this checkout}"
case "$BACKUP_DIR" in
    /*) ;;
    *) echo "Use an absolute backup directory" >&2; exit 1 ;;
esac
backup_root=$(cd "$BACKUP_DIR" && pwd -P)
case "$backup_root/" in
    "$(pwd -P)/"*) echo "Backups must be outside the checkout" >&2; exit 1 ;;
esac
umask 077
export COMPOSE_DISABLE_ENV_FILE=1
archive=$(mktemp "$backup_root/wordbingo-$(date -u +%Y%m%dT%H%M%SZ)-XXXXXX")
trap 'rm -f "$archive"' EXIT
docker compose -f compose.production.yml exec -T db pg_dump -U bootstrap -Fc -d wordbingo > "$archive"
docker compose -f compose.production.yml exec -T db pg_restore --list < "$archive" > /dev/null
mv "$archive" "$archive.dump"
trap - EXIT
printf 'Created %s.dump\n' "$archive"
