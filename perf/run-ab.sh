#!/usr/bin/env bash
# Interleaved A/B benchmark: cache-on vs cache-off, alternating at every concurrency level so both
# variants see the same machine state (thermal/power drift on a laptop otherwise biases a
# "run all of A, then all of B" comparison).
#
# Start two instances against the same PostgreSQL and Redis:
#   CACHE_ENABLED=true                    java -jar target/shopsphere-1.0.0.jar --spring.profiles.active=dev,perf
#   CACHE_ENABLED=false SERVER_PORT=8081  java -jar target/shopsphere-1.0.0.jar --spring.profiles.active=dev,perf
# then:  ./perf/run-ab.sh
#
# Overrides: ON_URL, OFF_URL, USERS, SCENARIOS, WARMUP, DURATION, PAUSE, ROUNDS, OUT.
set -euo pipefail

ON_URL="${ON_URL:-http://localhost:8080}"
OFF_URL="${OFF_URL:-http://localhost:8081}"
USERS="${USERS:-100 300 500 800}"
SCENARIOS="${SCENARIOS:-detail browse}"
WARMUP="${WARMUP:-15}"
DURATION="${DURATION:-30}"
PAUSE="${PAUSE:-5}"
ROUNDS="${ROUNDS:-1}"
DIR="$(cd "$(dirname "$0")" && pwd)"
OUT="${OUT:-$DIR/results/ab-results.csv}"
JAVA="${JAVA_HOME:+$JAVA_HOME/bin/}java"

mkdir -p "$(dirname "$OUT")"
[ -f "$OUT" ] || echo "round,label,scenario,users,requests,errors,throughput_rps,avg_ms,p50_ms,p90_ms,p95_ms,p99_ms,max_ms" > "$OUT"

run() { # label url scenario users round
  local line
  line=$("$JAVA" "$DIR/loadgen/LoadGen.java" --base "$2" --users "$4" --scenario "$3" \
         --warmup "$WARMUP" --duration "$DURATION" | tail -1)
  echo "$5,$1,$line" | tee -a "$OUT"
  sleep "$PAUSE"
}

for round in $(seq 1 "$ROUNDS"); do
  for scenario in $SCENARIOS; do
    for users in $USERS; do
      # alternate which variant goes first to cancel ordering effects
      if (( (round + users / 100) % 2 == 0 )); then
        run cache-on "$ON_URL" "$scenario" "$users" "$round"
        run cache-off "$OFF_URL" "$scenario" "$users" "$round"
      else
        run cache-off "$OFF_URL" "$scenario" "$users" "$round"
        run cache-on "$ON_URL" "$scenario" "$users" "$round"
      fi
    done
  done
done
