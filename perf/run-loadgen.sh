#!/usr/bin/env bash
# Runs the JDK load generator over the concurrency matrix against an already running ShopSphere
# instance and appends one CSV line per run.
#
#   1. Start the app:  CACHE_ENABLED=true  java -jar target/shopsphere-1.0.0.jar --spring.profiles.active=dev,perf
#   2. ./perf/run-loadgen.sh cache-on
#   3. Restart the app with CACHE_ENABLED=false (and FLUSHALL Redis), then ./perf/run-loadgen.sh cache-off
#
# Environment overrides: USERS ("100 300 500 800"), SCENARIOS ("detail browse"), WARMUP (s), DURATION (s),
# PAUSE (s between runs), BASE_URL, OUT (CSV file).
set -euo pipefail

LABEL="${1:?usage: run-loadgen.sh <label, e.g. cache-on>}"
USERS="${USERS:-100 300 500 800}"
SCENARIOS="${SCENARIOS:-detail browse}"
WARMUP="${WARMUP:-20}"
DURATION="${DURATION:-60}"
PAUSE="${PAUSE:-10}"
BASE_URL="${BASE_URL:-http://localhost:8080}"
DIR="$(cd "$(dirname "$0")" && pwd)"
OUT="${OUT:-$DIR/results/loadgen-results.csv}"
JAVA="${JAVA_HOME:+$JAVA_HOME/bin/}java"

mkdir -p "$(dirname "$OUT")"
[ -f "$OUT" ] || echo "label,scenario,users,requests,errors,throughput_rps,avg_ms,p50_ms,p90_ms,p95_ms,p99_ms,max_ms" > "$OUT"

for scenario in $SCENARIOS; do
  for users in $USERS; do
    line=$("$JAVA" "$DIR/loadgen/LoadGen.java" --base "$BASE_URL" --users "$users" --scenario "$scenario" \
           --warmup "$WARMUP" --duration "$DURATION" | tail -1)
    echo "$LABEL,$line" | tee -a "$OUT"
    sleep "$PAUSE"
  done
done
