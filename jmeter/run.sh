#!/usr/bin/env bash
# Load test:   ./jmeter/run.sh load      50 users, 30 s ramp-up, 2 min hold, fails over p95 200 ms or 1% errors
# Stress test: ./jmeter/run.sh stress    50 -> 100 -> 200 -> 400 -> 800 users with no think time, to find the limit
# The API must be running. Change the target with HOST and PORT.
set -euo pipefail
cd "$(dirname "$0")"
mode=${1:-load}
mkdir -p results
run() { # name users rampup duration think
  rm -rf "results/$1.jtl" "results/$1-html"
  jmeter -n -t wallet-api.jmx -l "results/$1.jtl" -j "results/$1.log" -e -o "results/$1-html" \
    -Jhost="${HOST:-localhost}" -Jport="${PORT:-8081}" -Jusers="$2" -Jrampup="$3" -Jduration="$4" -Jthink="$5"
}
case $mode in
  load)
    run load 50 30 150 200
    python3 report.py results/load.jtl --p95 200 --errors 1 ;;
  stress)
    for users in 50 100 200 400 800; do run "stress-$(printf %03d $users)" $users 10 50 0; done
    python3 report.py results/stress-*.jtl ;;
  *) echo "usage: $0 load|stress" >&2; exit 2 ;;
esac
