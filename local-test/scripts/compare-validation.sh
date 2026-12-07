#!/usr/bin/env bash
# Uploads the same file to the old validator-ws and the new flow-orchestrator-ws, waits for both
# to finish, and diffs their GET /validation/{key} responses.
#
#   local-test/scripts/compare-validation.sh <file> [<file> ...]
#
# Credentials: GBIF_USER (prompted if unset) and a password prompt; never stored or echoed.
# Overrides: OLD_URL, NEW_URL, TIMEOUT (seconds per file, default 1800), POLL (default 15),
# OUT (output directory, default ./compare-<timestamp>).
# Needs curl, jq and diff. Exit code: 0 all identical, 1 differences, 2 error.
set -euo pipefail

OLD_URL=${OLD_URL:-https://api.gbif-dev.org/v1/validation}
NEW_URL=${NEW_URL:-https://api.gbif-dev.org/v1/orchestrator/validation}
TIMEOUT=${TIMEOUT:-1800}
POLL=${POLL:-15}
OUT=${OUT:-compare-$(date +%Y%m%d-%H%M%S)}

[ $# -ge 1 ] || { sed -n '2,10p' "$0"; exit 2; }
for f in "$@"; do [ -f "$f" ] || { echo "No such file: $f" >&2; exit 2; }; done
command -v jq >/dev/null || { echo "jq is required" >&2; exit 2; }

if [ -z "${GBIF_USER:-}" ]; then read -rp "GBIF user: " GBIF_USER; fi
read -rsp "Password for $GBIF_USER: " GBIF_PASS; echo
# Credentials go to curl as a header on a file descriptor, not the command line. (A curl config
# line would mangle passwords containing " or \.)
auth() { printf 'Authorization: Basic %s\n' "$(printf '%s:%s' "$GBIF_USER" "$GBIF_PASS" | base64 | tr -d '\n')"; }

mkdir -p "$OUT"

# Fields that differ by nature between two runs; everything else must match.
NORMALIZE='del(.key, .created, .modified, .deleted, .sourceId, .clbDatasetKey, .clbValidationMessage)'

submit() { # base file -> key
  local resp
  resp=$(curl -sS --fail-with-body -H @<(auth) -F "file=@$2" "$1") || {
    echo "Upload to $1 failed: $resp" >&2; return 1; }
  jq -er '.key' <<<"$resp"
}

fetch() { curl -sS --fail-with-body -H @<(auth) "$1/$2"; }

terminal() { case "$1" in FINISHED|FAILED|ABORTED) return 0 ;; *) return 1 ;; esac; }

rc=0
for file in "$@"; do
  name=$(basename "$file")
  echo "== $name"
  old_key=$(submit "$OLD_URL" "$file") || { rc=2; continue; }
  new_key=$(submit "$NEW_URL" "$file") || { rc=2; continue; }
  echo "   old $OLD_URL/$old_key"
  echo "   new $NEW_URL/$new_key"

  deadline=$((SECONDS + TIMEOUT))
  old_status="" new_status=""
  while :; do
    terminal "$old_status" || { fetch "$OLD_URL" "$old_key" >"$OUT/$name.old.raw.json"
      old_status=$(jq -r '.status' "$OUT/$name.old.raw.json"); }
    terminal "$new_status" || { fetch "$NEW_URL" "$new_key" >"$OUT/$name.new.raw.json"
      new_status=$(jq -r '.status' "$OUT/$name.new.raw.json"); }
    printf '\r   old %-26s new %-26s' "$old_status" "$new_status"
    if terminal "$old_status" && terminal "$new_status"; then echo; break; fi
    if [ $SECONDS -ge $deadline ]; then echo; echo "   timed out after ${TIMEOUT}s" >&2; rc=2; break; fi
    sleep "$POLL"
  done

  jq -S "$NORMALIZE" "$OUT/$name.old.raw.json" >"$OUT/$name.old.json"
  jq -S "$NORMALIZE" "$OUT/$name.new.raw.json" >"$OUT/$name.new.json"
  if diff -u --label old --label new "$OUT/$name.old.json" "$OUT/$name.new.json" >"$OUT/$name.diff"; then
    echo "   identical"
    rm "$OUT/$name.diff"
  else
    echo "   DIFFERENT ($(grep -c '^[-+][^-+]' "$OUT/$name.diff") changed lines): $OUT/$name.diff"
    [ $rc -eq 0 ] && rc=1
  fi
done

echo "Results in $OUT/"
exit $rc
