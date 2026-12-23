#!/usr/bin/env bash
# Runs db-check.sql with psql against the environment's registry DB.
# Asks for the DB connection and the GBIF username to look up; psql asks for the password.
set -euo pipefail
DIR="$(cd "$(dirname "$0")" && pwd)"
read -rp "DB host${PGHOST:+ [$PGHOST]}: " H; H="${H:-${PGHOST:-}}"
read -rp "DB name${PGDATABASE:+ [$PGDATABASE]}: " D; D="${D:-${PGDATABASE:-}}"
read -rp "DB user${PGUSER:+ [$PGUSER]}: " DBU; DBU="${DBU:-${PGUSER:-}}"
read -rp "GBIF username to look up: " GU

# psql binds the username as a quoted literal via :'gbif_user'.
exec psql -h "$H" -d "$D" -U "$DBU" -W -v gbif_user="$GU" -P pager=off -f "$DIR/db-check.sql"
