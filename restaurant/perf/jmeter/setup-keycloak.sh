#!/usr/bin/env bash
# Creates the restaurant-loadtest client, the load-test customers and one restaurant owner in
# Keycloak, and links the owner to a seeded restaurant in restaurant_perf. Safe to run again.
set -euo pipefail

PERF_DB=${PERF_DB:-restaurant_perf}
USERS=500
PASSWORD=loadtest
OWNER_EMAIL=perf-owner-1@example.com
KCADM=(docker exec -i restaurant-keycloak /opt/keycloak/bin/kcadm.sh)

user_json() { # email first last role
  printf '{"username":"%s","email":"%s","firstName":"%s","lastName":"%s","enabled":true,"emailVerified":true,"realmRoles":["%s"],"credentials":[{"type":"password","value":"%s","temporary":false}]}' \
    "$1" "$1" "$2" "$3" "$4" "$PASSWORD"
}

import_json() {
  local users=()
  for n in $(seq 1 "$USERS"); do
    users+=("$(user_json "loadtest-$n@example.com" Load "Tester $n" default-roles-restaurant)")
  done
  # Kitchen permissions keep the owner from being signed up as a customer.
  users+=("$(user_json "$OWNER_EMAIL" Perf Owner RESTAURANT_OWNER)")
  local IFS=,
  cat <<EOF
{
  "ifResourceExists": "SKIP",
  "clients": [{
    "clientId": "restaurant-loadtest",
    "name": "Load test",
    "enabled": true,
    "publicClient": true,
    "standardFlowEnabled": false,
    "directAccessGrantsEnabled": true,
    "protocolMappers": [{
      "name": "restaurant-api audience",
      "protocol": "openid-connect",
      "protocolMapper": "oidc-audience-mapper",
      "config": {
        "included.client.audience": "restaurant-api",
        "access.token.claim": "true",
        "id.token.claim": "false",
        "introspection.token.claim": "true"
      }
    }]
  }],
  "users": [${users[*]}]
}
EOF
}

"${KCADM[@]}" config credentials --server http://localhost:8080 --realm master --user admin --password admin >/dev/null 2>&1

import_json | "${KCADM[@]}" create partialImport -r restaurant -o -f - \
  | python3 -I -c 'import json,sys; r=json.load(sys.stdin); print("Keycloak: added %s, skipped %s" % (r["added"], r["skipped"]))'

owner_id=$("${KCADM[@]}" get users -r restaurant -q "email=$OWNER_EMAIL" -q exact=true --fields id --format csv --noquotes)

updated=$(docker exec restaurant-postgres psql -U postgres -d "$PERF_DB" -qtAc \
  "UPDATE users SET user_keycloak_id = '$owner_id' WHERE user_email = '$OWNER_EMAIL' AND user_deleted_at IS NULL RETURNING 1" | wc -l)
if [ "$updated" -ne 1 ]; then
  echo "No $OWNER_EMAIL row in $PERF_DB: seed restaurant_perf first (perf/README.md)" >&2
  exit 1
fi
echo "$OWNER_EMAIL linked to Keycloak user $owner_id in $PERF_DB"
