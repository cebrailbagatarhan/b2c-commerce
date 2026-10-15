#!/usr/bin/env bash
# Migration dry run: restores a pg_dump into a THROWAWAY database, runs the application's Flyway migrations on it and
# prints before/after row counts for the key tables. Counts only - no row content, so no personal data is printed.
#
#   scripts/release/migration-dry-run.sh /path/to/backup.dump [/path/to/commerce-api.jar]
#
# The jar defaults to services/commerce-api/target/commerce-api-0.0.1-SNAPSHOT.jar (build with
# `./services/commerce-api/mvnw -f services/commerce-api/pom.xml -DskipTests package`). Use the SAME jar (image) that is
# about to be released.
#
# Connection: standard libpq variables PGHOST (default 127.0.0.1), PGPORT (default 5432), PGUSER (default postgres),
# PGPASSWORD. The user must be allowed to CREATE/DROP DATABASE. Safety rails:
#   - only a database named migration_dryrun_<random> is created and dropped; the server is never the production one:
#     a non-local PGHOST is refused unless ALLOW_REMOTE_HOST=1 (use a dedicated staging/scratch server, never prod);
#   - KEEP_DB=1 keeps the restored database for inspection (the script prints its name; drop it yourself afterwards).
# Dump formats: custom/directory/tar (pg_restore) or plain SQL (psql). Needs: psql, pg_restore, java (JDK 25), unzip.
# Exit code: 0 ok, 1 migration failed or a key table lost rows, 2 usage/safety error.
set -euo pipefail

DUMP="${1:-}"
JAR="${2:-services/commerce-api/target/commerce-api-0.0.1-SNAPSHOT.jar}"
[[ -n "$DUMP" && -e "$DUMP" ]] || { echo "Usage: $0 <pg_dump file> [commerce-api.jar]" >&2; exit 2; }
[[ -f "$JAR" ]] || { echo "Jar not found: $JAR (build it first)" >&2; exit 2; }

HOST="${PGHOST:-127.0.0.1}"
PORT="${PGPORT:-5432}"
USER_NAME="${PGUSER:-postgres}"
export PGHOST="$HOST" PGPORT="$PORT" PGUSER="$USER_NAME"
case "$HOST" in
  127.0.0.1 | localhost | ::1 | /*) ;;
  *) [[ "${ALLOW_REMOTE_HOST:-0}" == "1" ]] || { echo "Refusing non-local PGHOST=$HOST (set ALLOW_REMOTE_HOST=1 for a scratch server)." >&2; exit 2; } ;;
esac
for tool in psql pg_restore java unzip; do
  command -v "$tool" >/dev/null || { echo "Missing tool: $tool" >&2; exit 2; }
done

DB="migration_dryrun_$(date +%s)_$RANDOM"
WORK="$(mktemp -d)"
cleanup() {
  rm -rf "$WORK"
  if [[ "${KEEP_DB:-0}" == "1" ]]; then
    echo "KEEP_DB=1: database $DB left in place; drop it with: psql -c 'drop database \"$DB\"'"
  else
    psql --quiet --dbname=postgres --command "drop database if exists \"$DB\" with (force)" >/dev/null 2>&1 || true
  fi
}
trap cleanup EXIT

# Key tables (existence is checked per table because the dump may predate a table). No personal data is selected.
TABLES=(
  catalog_products catalog_skus catalog_categories
  customer_accounts customer_addresses
  commerce_orders commerce_order_lines
  payment_attempts payment_refunds
  inventory_reservations
  invoice_documents invoice_document_files
  carrier_shipments
  return_requests
  product_reviews
  staff_accounts staff_audit_events
  flyway_schema_history
)

counts() {
  local out="$1" table exists
  : >"$out"
  for table in "${TABLES[@]}"; do
    exists="$(psql --dbname="$DB" --tuples-only --no-align --command "select to_regclass('public.$table') is not null")"
    if [[ "$exists" == "t" ]]; then
      printf '%s %s\n' "$table" "$(psql --dbname="$DB" --tuples-only --no-align --command "select count(*) from public.$table")" >>"$out"
    else
      printf '%s -\n' "$table" >>"$out"
    fi
  done
}

echo "== Creating throwaway database $DB on $HOST:$PORT"
psql --quiet --dbname=postgres --command "create database \"$DB\""

echo "== Restoring $(basename "$DUMP")"
if pg_restore --list "$DUMP" >/dev/null 2>&1; then
  # --no-owner/--no-privileges: the scratch server does not have the production roles.
  pg_restore --dbname="$DB" --no-owner --no-privileges --exit-on-error "$DUMP"
else
  psql --quiet --dbname="$DB" --set ON_ERROR_STOP=1 --file "$DUMP" >/dev/null
fi

counts "$WORK/before"
LAST_VERSION="$(psql --dbname="$DB" --tuples-only --no-align --command \
  "select coalesce(max(version::int), 0) from flyway_schema_history where success" 2>/dev/null || echo "?")"
echo "== Restored schema is at Flyway version ${LAST_VERSION:-?}"

echo "== Running the application's migrations from $(basename "$JAR")"
unzip -q "$JAR" 'BOOT-INF/classes/*' 'BOOT-INF/lib/*' -d "$WORK/app"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
STATUS=0
java -cp "$WORK/app/BOOT-INF/classes:$WORK/app/BOOT-INF/lib/*" "$SCRIPT_DIR/FlywayMigrate.java" \
  "jdbc:postgresql://$HOST:$PORT/$DB" "$USER_NAME" || STATUS=$?
if ((STATUS != 0)); then
  echo "MIGRATION FAILED (exit $STATUS). Do not release this build against this data."
  exit 1
fi

counts "$WORK/after"
echo
printf '%-28s %12s %12s %10s\n' "table" "before" "after" "change"
LOST=0
while read -r table before; do
  after="$(awk -v t="$table" '$1 == t { print $2 }' "$WORK/after")"
  if [[ "$before" == "-" || "$after" == "-" ]]; then
    printf '%-28s %12s %12s %10s\n' "$table" "$before" "$after" "new"
    continue
  fi
  printf '%-28s %12s %12s %+10d\n' "$table" "$before" "$after" "$((after - before))"
  if [[ "$table" != "flyway_schema_history" ]] && ((after < before)); then LOST=1; fi
done <"$WORK/before"

if ((LOST == 1)); then
  echo
  echo "FAILED: a key table has fewer rows after migration. A migration must not lose data."
  exit 1
fi
echo
echo "Migration dry run passed."
