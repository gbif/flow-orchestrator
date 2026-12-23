#!/usr/bin/env bash
# Lists your validations on the orchestrator ws and prints the detail of each.
# Usage: ./api-check.sh [ENV]   ENV = dev (default), uat, lab, ..., prod
#   prod -> api.gbif.org, anything else -> api.gbif-<ENV>.org
# Prompts for your GBIF credentials; nothing is stored.
set -euo pipefail
ENV="${1:-dev}"
if [[ "$ENV" == prod ]]; then HOST=api.gbif.org; else HOST="api.gbif-$ENV.org"; fi
BASE="https://$HOST/v1/orchestrator/validation"
read -rp "GBIF username: " U
read -rsp "Password: " P; echo
AUTH=(-u "$U:$P")

echo "== GET $BASE?limit=50"
LIST=$(curl -sS "${AUTH[@]}" -w '\n%{http_code}' "$BASE?limit=50")
CODE=${LIST##*$'\n'}; BODY=${LIST%$'\n'*}
echo "HTTP $CODE"
echo "$BODY" | jq '{offset, limit, count, results: [.results[] | {key, status, fileFormat, file, created, modified}]}' 2>/dev/null || echo "$BODY"

for k in $(echo "$BODY" | jq -r '.results[].key' 2>/dev/null); do
  echo; echo "== GET $BASE/$k"
  curl -sS "${AUTH[@]}" -w '\nHTTP %{http_code}\n' "$BASE/$k" | jq -c . 2>/dev/null || true
done
