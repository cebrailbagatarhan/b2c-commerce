#!/bin/sh
set -eu

java -jar /app/commerce-api.jar &
API_PID=$!

cleanup() {
  kill "$API_PID" 2>/dev/null || true
}
trap cleanup INT TERM EXIT

exec npm run start
