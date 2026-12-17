#!/usr/bin/env bash
set -euo pipefail
umask 077

root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
compose=(docker compose --project-directory "$root" -f "$root/compose.release.yaml")

case "${1:-}" in
  backup)
    directory="${2:-$root/backups}"
    mkdir -p -- "$directory"
    temp="$(mktemp "$directory/.campusforge-XXXXXX")"
    trap 'rm -f -- "$temp"' EXIT
    "${compose[@]}" exec -T postgres sh -c \
      'pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" --format=custom --no-owner --no-privileges' > "$temp"
    backup="${temp%/*}/campusforge-$(date -u +%Y%m%dT%H%M%SZ)-${temp##*-}.dump"
    mv -- "$temp" "$backup"
    trap - EXIT
    printf '%s\n' "$backup"
    ;;
  verify)
    backup="${2:?Provide the path to a trusted .dump file}"
    test -s "$backup"
    scratch="campusforge_restore_$(date +%s)_${RANDOM}${RANDOM}"
    "${compose[@]}" exec -T postgres sh -c 'createdb -U "$POSTGRES_USER" "$1"' _ "$scratch"
    cleanup() {
      "${compose[@]}" exec -T postgres sh -c 'dropdb -U "$POSTGRES_USER" "$1"' _ "$scratch"
    }
    trap cleanup EXIT
    "${compose[@]}" exec -T postgres sh -c \
      'pg_restore -U "$POSTGRES_USER" -d "$1" --no-owner --no-privileges --single-transaction --exit-on-error' \
      _ "$scratch" < "$backup"
    "${compose[@]}" exec -T postgres sh -c \
      'psql -X -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$1" -c "SELECT count(*) AS restored_projects FROM project;" -c "SELECT version, description FROM flyway_schema_history WHERE success ORDER BY installed_rank DESC LIMIT 1;"' \
      _ "$scratch"
    ;;
  *)
    printf 'Usage: %s backup [directory] | verify path/to/backup.dump\n' "$0" >&2
    exit 2
    ;;
esac
