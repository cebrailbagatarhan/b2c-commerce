#!/usr/bin/env bash
# Release smoke test for the storefront/commerce-api stack. Anonymous requests only: no credentials, no cookies, and nothing
# from a response body or header value is printed (only status codes and header NAMES), so it is safe in CI logs.
#
#   STOREFRONT_URL=https://magaza.example ADMIN_URL=https://panel.example API_URL=https://api.example \
#     scripts/release/smoke.sh
#
# Optional:
#   SMOKE_TIMEOUT        per-request limit in seconds (default 15)
#   SMOKE_RETRIES        attempts for the health endpoints while a service is still starting (default 20, 3 s apart)
#   SMOKE_ALLOW_REPORT_ONLY=1   accept Content-Security-Policy-Report-Only instead of an enforced policy
#   SMOKE_SKIP_ADMIN=1 / SMOKE_SKIP_STOREFRONT=1   leave a service out (e.g. a CI job that only starts some of them)
# Exit code: 0 all checks passed, 1 at least one failed, 2 usage error.
set -euo pipefail

TIMEOUT="${SMOKE_TIMEOUT:-15}"
RETRIES="${SMOKE_RETRIES:-20}"
ALLOW_REPORT_ONLY="${SMOKE_ALLOW_REPORT_ONLY:-0}"
SKIP_ADMIN="${SMOKE_SKIP_ADMIN:-0}"
SKIP_STOREFRONT="${SMOKE_SKIP_STOREFRONT:-0}"

usage() {
  echo "Usage: API_URL=... [STOREFRONT_URL=...] [ADMIN_URL=...] $0" >&2
  exit 2
}

strip_slash() {
  local value="$1"
  while [[ "$value" == */ ]]; do value="${value%/}"; done
  printf '%s' "$value"
}

API_URL="$(strip_slash "${API_URL:-}")"
STOREFRONT_URL="$(strip_slash "${STOREFRONT_URL:-}")"
ADMIN_URL="$(strip_slash "${ADMIN_URL:-}")"
[[ -n "$API_URL" ]] || usage
[[ "$SKIP_STOREFRONT" == "1" || -n "$STOREFRONT_URL" ]] || usage
[[ "$SKIP_ADMIN" == "1" || -n "$ADMIN_URL" ]] || usage
for url in "$API_URL" "$STOREFRONT_URL" "$ADMIN_URL"; do
  [[ -z "$url" || "$url" =~ ^https?://[^[:space:]]+$ ]] || { echo "Not an http(s) URL: $url" >&2; exit 2; }
done

WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
FAILURES=0
CHECKS=0

pass() { CHECKS=$((CHECKS + 1)); printf 'ok    %s\n' "$1"; }
fail() { CHECKS=$((CHECKS + 1)); FAILURES=$((FAILURES + 1)); printf 'FAIL  %s\n' "$1"; }
warn() { printf 'warn  %s\n' "$1"; }

# fetch URL -> sets STATUS, writes headers to $WORK/h and body to $WORK/b. Never follows redirects.
fetch() {
  STATUS="$(curl --silent --show-error --max-time "$TIMEOUT" --output "$WORK/b" --dump-header "$WORK/h" \
    --write-out '%{http_code}' "$1" 2>/dev/null || true)"
  [[ -n "$STATUS" ]] || STATUS=000
}

header_present() {
  grep -qi "^$1:" "$WORK/h"
}

wait_healthy() {
  local label="$1" url="$2" pattern="$3" attempt
  for ((attempt = 1; attempt <= RETRIES; attempt++)); do
    fetch "$url"
    if [[ "$STATUS" == "200" ]] && grep -Eq "$pattern" "$WORK/b"; then
      pass "$label health"
      return 0
    fi
    sleep 3
  done
  fail "$label health did not report ready (last status $STATUS)"
}

check_security_headers() {
  local label="$1" url="$2"
  fetch "$url"
  if [[ "$STATUS" != "200" ]]; then
    fail "$label $url expected 200, got $STATUS"
    return
  fi
  pass "$label loads ($STATUS)"
  local missing=()
  header_present "X-Content-Type-Options" || missing+=("X-Content-Type-Options")
  header_present "X-Frame-Options" || missing+=("X-Frame-Options")
  header_present "Referrer-Policy" || missing+=("Referrer-Policy")
  if header_present "Content-Security-Policy"; then
    :
  elif [[ "$ALLOW_REPORT_ONLY" == "1" ]] && header_present "Content-Security-Policy-Report-Only"; then
    warn "$label CSP is report-only"
  else
    missing+=("Content-Security-Policy")
  fi
  if ((${#missing[@]} == 0)); then
    pass "$label security headers present"
  else
    fail "$label missing headers: ${missing[*]}"
  fi
  case "$url" in
    https://*) header_present "Strict-Transport-Security" || warn "$label has no Strict-Transport-Security (set at the edge?)" ;;
  esac
}

# --- API ---------------------------------------------------------------------------------------------
echo "== API"
wait_healthy "api" "$API_URL/actuator/health" '"status" *: *"UP"'

fetch "$API_URL/api/v1/catalog/categories"
CATEGORY_SLUG=""
if [[ "$STATUS" == "200" ]] && jq -e 'type == "array"' "$WORK/b" >/dev/null 2>&1; then
  pass "public catalog categories answer"
  CATEGORY_SLUG="$(jq -r '[.[] | select(.slug != null) | .slug][0] // empty' "$WORK/b")"
else
  fail "public catalog categories expected a JSON list with 200, got $STATUS"
fi

fetch "$API_URL/api/v1/catalog/products?page=0&size=1"
PRODUCT_SLUG=""
if [[ "$STATUS" == "200" ]] && jq -e '.items | type == "array"' "$WORK/b" >/dev/null 2>&1; then
  pass "public catalog products answer"
  PRODUCT_SLUG="$(jq -r '[.items[] | select(.slug != null) | .slug][0] // empty' "$WORK/b")"
  if grep -Eqi 'fiyat1|b2b_price|cost_price|purchase_price' "$WORK/b"; then
    fail "public catalog response contains non-public price fields"
  else
    pass "public catalog response has no non-public price fields"
  fi
else
  fail "public catalog products expected a JSON page with 200, got $STATUS"
fi

fetch "$API_URL/api/v1/catalog/products?page=-1&size=1"
if [[ "$STATUS" == "400" ]]; then pass "api rejects an invalid page (400)"; else fail "api invalid page expected 400, got $STATUS"; fi

fetch "$API_URL/actuator/health"
if header_present "X-Content-Type-Options"; then
  pass "api sends X-Content-Type-Options"
else
  fail "api missing X-Content-Type-Options"
fi

# --- Storefront --------------------------------------------------------------------------------------
if [[ "$SKIP_STOREFRONT" != "1" ]]; then
  echo "== Storefront"
  wait_healthy "storefront" "$STOREFRONT_URL/health" '"status" *: *"ok"'
  check_security_headers "storefront home" "$STOREFRONT_URL/"
  if [[ -n "$CATEGORY_SLUG" ]]; then
    check_security_headers "storefront category" "$STOREFRONT_URL/kategori/$CATEGORY_SLUG"
  else
    warn "no category in the catalog: category page not checked"
  fi
  if [[ -n "$PRODUCT_SLUG" ]]; then
    check_security_headers "storefront product" "$STOREFRONT_URL/urun/$PRODUCT_SLUG"
  else
    warn "no product in the catalog: product page not checked"
  fi
fi

# --- Admin -------------------------------------------------------------------------------------------
if [[ "$SKIP_ADMIN" != "1" ]]; then
  echo "== Admin"
  wait_healthy "admin" "$ADMIN_URL/health" '"status" *: *"ok"'
  # The panel renders its login form for anonymous visitors; the HTML must carry the same protections.
  check_security_headers "admin login" "$ADMIN_URL/"
fi

echo
if ((FAILURES > 0)); then
  printf 'Smoke test FAILED: %d of %d checks failed.\n' "$FAILURES" "$CHECKS"
  exit 1
fi
printf 'Smoke test passed: %d checks.\n' "$CHECKS"
