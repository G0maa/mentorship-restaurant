#!/usr/bin/env bash
# Runs one plan (login, cart-order, dashboard) in the JMeter image against the running application and
# writes perf/jmeter/out/<plan>/: results.jtl, the HTML report and actuator.txt.
# Extra arguments go to JMeter, e.g. -Jthreads=5.
set -euo pipefail

PLAN=$1; shift
if [ "$PLAN" = dashboard ]; then
  restaurant_arg=0
  for arg in "$@"; do
    case $arg in -JrestaurantId=*) restaurant_arg=1 ;; esac
  done
  if [ "$restaurant_arg" -eq 0 ]; then
    echo "dashboard needs -JrestaurantId=<id>; see perf/README.md" >&2
    exit 1
  fi
fi
DIR=$(cd "$(dirname "$0")" && pwd)
OUT=$DIR/out/$PLAN

if ! curl -fs http://localhost:8080/actuator/health | grep -q '"UP"'; then
  echo "The application is not up on :8080; start it as perf/README.md says" >&2
  exit 1
fi

rm -rf "$OUT"
mkdir -p "$OUT"
touch "$OUT/.running"
"$DIR/actuator-snapshot.sh" "$OUT" &
sampler=$!

status=0
# Host network, so localhost:8180 is the same issuer the application expects.
docker run --rm --network host --user "$(id -u):$(id -g)" -v "$DIR:/plans" alpine/jmeter:5.6.3 \
  -n -t "/plans/$PLAN.jmx" -l "/plans/out/$PLAN/results.jtl" -j "/plans/out/$PLAN/jmeter.log" \
  -e -o "/plans/out/$PLAN/report" -Jjmeter.reportgenerator.temp_dir="/plans/out/$PLAN/tmp" -Jitems=/plans/out/items.csv "$@" || status=$?

rm -f "$OUT/.running"
wait "$sampler" || echo "Actuator sampling failed; see above" >&2

if [ -f "$OUT/report/statistics.json" ]; then
  python3 -I - "$OUT/report/statistics.json" <<'PY'
import json, sys
stats = json.load(open(sys.argv[1]))
print("label | samples | error % | mean ms | p90 ms | p99 ms | req/s")
for label, s in stats.items():
    print("%s | %d | %.2f | %.0f | %.0f | %.0f | %.1f" % (label, s["sampleCount"], s["errorPct"],
          s["meanResTime"], s["pct1ResTime"], s["pct3ResTime"], s["throughput"]))
PY
fi
cat "$OUT/actuator.txt" 2>/dev/null || true
exit "$status"
