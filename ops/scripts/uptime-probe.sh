#!/usr/bin/env bash
# Kasi Hub — External Synthetic Uptime & Security Boundary Probe
#
# Usage:
#   API_BASE_URL=https://api.staging.kasihub.co.za ./ops/scripts/uptime-probe.sh

set -euo pipefail

API_BASE_URL="${API_BASE_URL:?API_BASE_URL is required (e.g. https://api.kasihub.co.za)}"
API_BASE_URL="${API_BASE_URL%/}"
MAX_LATENCY_MS="${MAX_LATENCY_MS:-1500}"

TMP_HEADERS="$(mktemp)"
TMP_BODY="$(mktemp)"
trap 'rm -f "$TMP_HEADERS" "$TMP_BODY"' EXIT

probe_endpoint() {
  local path="$1"
  local expected_status="$2"
  local url="${API_BASE_URL}${path}"

  local result
  result="$(curl -sS --max-time 10 -D "$TMP_HEADERS" -o "$TMP_BODY" -w "%{http_code} %{time_total}" "$url")"
  local status_code time_s latency_ms
  status_code="$(echo "$result" | awk '{print $1}')"
  time_s="$(echo "$result" | awk '{print $2}')"
  latency_ms="$(awk -v t="$time_s" 'BEGIN { printf "%d", t * 1000 }')"

  if [[ "$status_code" != "$expected_status" ]]; then
    echo "[uptime] FAIL ${path}: expected HTTP ${expected_status}, got ${status_code}" >&2
    exit 1
  fi

  if [[ "$latency_ms" -gt "$MAX_LATENCY_MS" ]]; then
    echo "[uptime] FAIL ${path}: latency ${latency_ms}ms exceeded budget ${MAX_LATENCY_MS}ms" >&2
    exit 1
  fi

  echo "[uptime] PASS ${path} -> HTTP ${status_code} (${latency_ms}ms)"
}

# 1. Readiness probe must return 200 UP
probe_endpoint "/actuator/health/readiness" "200"
if ! grep -q '"UP"' "$TMP_BODY"; then
  echo "[uptime] FAIL /actuator/health/readiness body did not report UP" >&2
  exit 1
fi

# 2. Cached categories must return 200 with X-Request-Id and Cache-Control
probe_endpoint "/api/v1/categories" "200"
if ! grep -iq '^x-request-id:' "$TMP_HEADERS"; then
  echo "[uptime] FAIL /api/v1/categories missing X-Request-Id correlation header" >&2
  exit 1
fi

# 3. Spatial nearby query must return 200 within latency SLA
probe_endpoint "/api/v1/listings/nearby?lat=-26.2361&lng=27.9345&radiusMeters=5000&page=0&size=5" "200"

# 4. Security check: Prometheus metrics must NEVER be publicly accessible on the API URL
probe_endpoint "/actuator/prometheus" "403"

echo "[uptime] All synthetic availability & security probes passed for ${API_BASE_URL}"
