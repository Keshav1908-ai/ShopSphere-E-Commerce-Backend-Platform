#!/usr/bin/env bash
# Runs the JMeter plan in non-GUI mode for one scenario across the concurrency levels and writes
# a .jtl plus an HTML dashboard per run under perf/jmeter/results/ (git-ignored).
#
#   ./perf/jmeter/run-jmeter.sh <scenario> <label>
#     scenario: auth | listing | search | detail | cart | order | mixed
#     label:    free text recorded in the folder name, e.g. cache-on / cache-off
#
# Start the app first with:  java -jar target/shopsphere-1.0.0.jar --spring.profiles.active=dev,perf
# (perf disables auth rate limiting, which would otherwise reject a load test from one IP).
# Environment overrides: USERS ("100 300 500 800"), RAMPUP (s), DURATION (s), HOST, PORT, JMETER (binary).
set -euo pipefail

SCENARIO="${1:?usage: run-jmeter.sh <scenario> <label>}"
LABEL="${2:?usage: run-jmeter.sh <scenario> <label>}"
USERS="${USERS:-100 300 500 800}"
RAMPUP="${RAMPUP:-30}"
DURATION="${DURATION:-120}"
HOST="${HOST:-localhost}"
PORT="${PORT:-8080}"
JMETER="${JMETER:-jmeter}"
DIR="$(cd "$(dirname "$0")" && pwd)"

for users in $USERS; do
  out="$DIR/results/$LABEL-$SCENARIO-$users"
  rm -rf "$out" "$out.jtl"
  mkdir -p "$DIR/results"
  "$JMETER" -n -t "$DIR/shopsphere-load-test.jmx" \
    -J"$SCENARIO.threads=$users" -Jrampup="$RAMPUP" -Jduration="$DURATION" -Jhost="$HOST" -Jport="$PORT" \
    -l "$out.jtl" -e -o "$out"
  echo "Report: $out/index.html"
  sleep 15
done
