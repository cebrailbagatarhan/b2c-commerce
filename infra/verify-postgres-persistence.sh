#!/usr/bin/env bash
# Disposable CI-only probe. Never targets the development/default Compose project.
set -euo pipefail
if [[ "${GITHUB_ACTIONS:-}" != "true" || ! "${GITHUB_RUN_ID:-}" =~ ^[0-9]+$ || ! "${GITHUB_RUN_ATTEMPT:-}" =~ ^[0-9]+$ ]]; then
  echo 'This probe requires a disposable GitHub Actions runner.' >&2
  exit 1
fi
project="h29-persistence-${GITHUB_RUN_ID}-${GITHUB_RUN_ATTEMPT}"
compose=(docker compose -p "$project" -f infra/compose.dev.yml)
backup=$(mktemp)
cleanup() {
  rm -f "$backup"
  "${compose[@]}" down --volumes --remove-orphans
}
trap cleanup EXIT
"${compose[@]}" up -d --wait postgres
"${compose[@]}" exec -T postgres psql -U commerce -d commerce -v ON_ERROR_STOP=1 -c \
  "CREATE TABLE persistence_probe (id integer PRIMARY KEY, amount numeric(12,2) NOT NULL); INSERT INTO persistence_probe VALUES (29, 123.45);"
"${compose[@]}" up -d --force-recreate --wait postgres
actual=$("${compose[@]}" exec -T postgres psql -U commerce -d commerce -Atqc 'SELECT id, amount FROM persistence_probe')
[[ "$actual" == '29|123.45' ]]
"${compose[@]}" exec -T postgres pg_dump -U commerce -d commerce --format=custom > "$backup"
"${compose[@]}" exec -T postgres createdb -U commerce commerce_restore
"${compose[@]}" exec -T postgres pg_restore -U commerce -d commerce_restore --no-owner --no-privileges --exit-on-error < "$backup"
restored=$("${compose[@]}" exec -T postgres psql -U commerce -d commerce_restore -Atqc 'SELECT id, amount FROM persistence_probe')
[[ "$restored" == "$actual" ]]
echo 'PASS: Compose data survives container replacement; custom-format backup restores to a separate database.'
