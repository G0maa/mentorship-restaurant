#!/usr/bin/env bash
# Samples the connection pool every second while <out-dir>/.running exists, then writes
# <out-dir>/actuator.txt: pool maxima and http.server.requests per endpoint.
set -euo pipefail

OUT=$1
API=${API:-http://localhost:8080}
KC=${KC:-http://localhost:8180}

# The owner is already linked, so reading metrics as them signs nobody up.
login() {
  curl -fs -d grant_type=password -d client_id=restaurant-loadtest \
  -d username=perf-owner-1@example.com -d password=loadtest \
  "$KC/realms/restaurant/protocol/openid-connect/token" \
  | python3 -I -c 'import json,sys; print(json.load(sys.stdin)["access_token"])'
}
# Access tokens last five minutes, which a long run outlasts, so the loop renews it.
token=$(login)

metric() { curl -fs -H "Authorization: Bearer $token" "$API/actuator/metrics/$1"; }
value() { metric "$1" | python3 -I -c 'import json,sys; print(json.load(sys.stdin)["measurements"][0]["value"])'; }

echo "epoch,active,pending" > "$OUT/hikari.csv"
i=0
while [ -e "$OUT/.running" ]; do
  i=$((i + 1)); [ $((i % 60)) -eq 0 ] && token=$(login)
  echo "$(date +%s),$(value hikaricp.connections.active),$(value hikaricp.connections.pending)" >> "$OUT/hikari.csv"
  sleep 1
done

token=$(login)
{
  python3 -I - "$OUT/hikari.csv" <<'PY'
import csv, sys
rows = list(csv.DictReader(open(sys.argv[1])))
for col in ("active", "pending"):
    print("hikaricp.connections.%s max: %s" % (col, max((float(r[col]) for r in rows), default=0)))
PY
  echo
  echo "uri | method | count | mean ms | max ms"
  for uri in $(metric http.server.requests | python3 -I -c '
import json,sys
tags = {t["tag"]: t["values"] for t in json.load(sys.stdin)["availableTags"]}
print("\n".join(sorted(u for u in tags["uri"] if u.startswith("/api/"))))'); do
    for method in GET POST; do
      metric "http.server.requests?tag=uri:$uri&tag=method:$method" 2>/dev/null \
        | python3 -I -c '
import json,sys
m = {x["statistic"]: x["value"] for x in json.load(sys.stdin)["measurements"]}
print("%s | %s | %d | %.1f | %.1f" % (sys.argv[1], sys.argv[2], m["COUNT"], 1000 * m["TOTAL_TIME"] / m["COUNT"], 1000 * m["MAX"]))' "$uri" "$method" || true
    done
  done
} > "$OUT/actuator.txt"
