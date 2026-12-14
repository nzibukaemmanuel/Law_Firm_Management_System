#!/usr/bin/env sh
# Smoke test against a running stack: health, security headers, anonymous API blocked.
# Usage: scripts/verify-stack.sh [base-url]   default http://localhost:8080
set -eu
BASE="${1:-http://localhost:8080}"; fail=0
check() { if [ "$2" = "$3" ]; then echo "ok   $1"; else echo "FAIL $1 (expected $3, got $2)"; fail=1; fi; }
check "web health"           "$(curl -s -o /dev/null -w '%{http_code}' "$BASE/healthz")" 200
check "api health"           "$(curl -s -o /dev/null -w '%{http_code}' "$BASE/api/v1/system/info")" 200
check "anonymous API denied" "$(curl -s -o /dev/null -w '%{http_code}' "$BASE/api/v1/clients")" 401
check "swagger hidden"       "$(curl -s -o /dev/null -w "%{http_code}" "$BASE/api/v1/docs")" 404
check "CSP present"          "$(curl -sI "$BASE/" | grep -ci '^content-security-policy')" 1
check "nosniff present"      "$(curl -sI "$BASE/" | grep -ci '^x-content-type-options')" 1
exit $fail
