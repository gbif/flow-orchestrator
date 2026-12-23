#!/usr/bin/env bash
# Copies validator-ws's validation table into orchestrator.validation (see validator-ws-data.md).
#
#   db/migration/validator-ws-data.sh [--dry-run] [--full] <validator-db> <registry-db>
#
# Each database is a libpq connection string or URI without a password, e.g.
#   "host=pg1.example.org dbname=validator user=validator"
#   "postgresql://orchestrator@pg2.example.org/registry"
# psql asks for each password, or reads ~/.pgpass. Connect to the registry database as the
# orchestrator role (the owner of the table).
#
# Incremental and re-runnable, so you can copy early, while validator-ws still runs, and again at
# the cutover. Each run exports only the validator rows created, changed or deleted since the
# latest greatest(modified, deleted) already in orchestrator.validation, less one hour (validator-ws
# stamps rows with its transaction start, so a row can commit a little after a later stamp). An
# empty orchestrator.validation, or --full, exports every row. A copied key that is already there
# is overwritten with the validator-ws row; identical rows are left alone. Do not run it after the
# gateway points at flow-orchestrator-ws, or it overwrites what the new service has written since.
#
# All in one transaction, which is rolled back if any copied row differs from its source after
# the copy, or if orchestrator.validation does not end with as many rows as the validator database
# (then run with --full). --dry-run copies, checks and always rolls back.
# Needs psql 10 or later.
set -euo pipefail

DRY_RUN=0
FULL=0
while [ $# -gt 0 ]; do
  case $1 in
    --dry-run) DRY_RUN=1; shift ;;
    --full) FULL=1; shift ;;
    *) break ;;
  esac
done
[ $# -eq 2 ] || { sed -n '2,24p' "$0"; exit 2; }
OLD=$1
NEW=$2

# ISO dates with offsets, so timestamps survive the CSV round trip unchanged.
export PGOPTIONS="${PGOPTIONS:-} -c datestyle=ISO,YMD"
psql_() { psql -X -q -v ON_ERROR_STOP=1 "$@"; }

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
csv=$work/validation.csv
total=$work/total

echo "== registry database: what is already copied"
if [ "$FULL" = 1 ]; then
  since=-infinity
else
  # validator-ws timestamps copied as they are, so this compares the validator clock with itself.
  since=$(psql_ -d "$NEW" -At -c "
    SELECT coalesce(max(greatest(modified, deleted)) - interval '1 hour', '-infinity')
    FROM orchestrator.validation")
fi
echo "copying rows created, changed or deleted since: $since"

# psql does not expand variables in \copy, so the values are put into the SQL here.
sql_with_vars() { sed -e "s|@CSV@|$csv|g" -e "s|@TOTAL@|$total|g" -e "s|@SINCE@|$since|g"; }

echo "== validator database"
# One session, so psql asks for this password once. One snapshot, so the counts and the export
# agree while validator-ws keeps writing.
sql_with_vars <<'SQL' | psql_ -d "$OLD" -At
BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY;
SELECT 'rows:            ' || count(*) FROM validation;
SELECT 'not deleted:     ' || count(*) FROM validation WHERE deleted IS NULL;
SELECT 'still running:   ' || count(*) FROM validation
 WHERE deleted IS NULL
   AND status IN ('DOWNLOADING','SUBMITTED','RUNNING','QUEUED','WAITING_FOR_CHECKLISTBANK');

-- validation_report only ever existed on an unreleased pipelines branch. Stop if it has rows here.
SELECT to_regclass('validation_report') IS NOT NULL AS has_report \gset
\if :has_report
  SELECT count(*) > 0 AS report_rows FROM validation_report \gset
  \if :report_rows
    DO $$ BEGIN
      RAISE EXCEPTION 'validation_report has rows: copy them by hand first (validator-ws-data.md)';
    END $$;
  \endif
\endif

SELECT 'to copy:         ' || count(*) FROM validation
 WHERE greatest(modified, deleted) >= '@SINCE@'::timestamptz;

-- For the row count check on the registry side.
\copy (SELECT count(*) FROM validation) TO '@TOTAL@'

-- Created, changed or (soft) deleted since the last copy. Every write of validator-ws sets
-- modified, except delete, which only sets deleted. greatest() ignores a null deleted.
-- notification_emails: text[] -> JSON array text. Enums and json -> text.
\copy (SELECT key, source_id, installation_key, to_json(notification_emails)::text, status::text, file_format::text, username, file, file_size, clb_dataset_key, clb_validation_message, dataset::text, metrics::text, created, modified, deleted FROM validation WHERE greatest(modified, deleted) >= '@SINCE@'::timestamptz) TO '@CSV@' WITH (FORMAT csv)
COMMIT;
SQL

echo "== registry database"
if [ "$DRY_RUN" = 1 ]; then end=ROLLBACK; else end=COMMIT; fi
sql_with_vars <<'SQL' | psql_ -d "$NEW" -v end="$end" -v source_rows="$(cat "$total")"
\set QUIET on
BEGIN;
CREATE TEMP TABLE validation_in (LIKE orchestrator.validation) ON COMMIT DROP;
\copy validation_in FROM '@CSV@' WITH (FORMAT csv)

WITH upserted AS (
  INSERT INTO orchestrator.validation AS v
    (key, source_id, installation_key, notification_emails, status, file_format, username, file,
     file_size, clb_dataset_key, clb_validation_message, dataset, metrics, created, modified,
     deleted)
  SELECT key, source_id, installation_key, notification_emails, status, file_format, username,
         file, file_size, clb_dataset_key, clb_validation_message, dataset, metrics, created,
         modified, deleted
  FROM validation_in
  ON CONFLICT (key) DO UPDATE SET
    source_id = EXCLUDED.source_id, installation_key = EXCLUDED.installation_key,
    notification_emails = EXCLUDED.notification_emails, status = EXCLUDED.status,
    file_format = EXCLUDED.file_format, username = EXCLUDED.username, file = EXCLUDED.file,
    file_size = EXCLUDED.file_size, clb_dataset_key = EXCLUDED.clb_dataset_key,
    clb_validation_message = EXCLUDED.clb_validation_message, dataset = EXCLUDED.dataset,
    metrics = EXCLUDED.metrics, created = EXCLUDED.created, modified = EXCLUDED.modified,
    deleted = EXCLUDED.deleted
  -- Rows already identical are not rewritten (and not returned).
  WHERE (v.source_id, v.installation_key, v.notification_emails, v.status, v.file_format,
         v.username, v.file, v.file_size, v.clb_dataset_key, v.clb_validation_message, v.dataset,
         v.metrics, v.created, v.modified, v.deleted)
        IS DISTINCT FROM
        (EXCLUDED.source_id, EXCLUDED.installation_key, EXCLUDED.notification_emails,
         EXCLUDED.status, EXCLUDED.file_format, EXCLUDED.username, EXCLUDED.file,
         EXCLUDED.file_size, EXCLUDED.clb_dataset_key, EXCLUDED.clb_validation_message,
         EXCLUDED.dataset, EXCLUDED.metrics, EXCLUDED.created, EXCLUDED.modified,
         EXCLUDED.deleted)
  RETURNING (xmax = 0) AS inserted
)
SELECT count(*) FILTER (WHERE inserted)     AS inserted,
       count(*) FILTER (WHERE NOT inserted) AS updated,
       (SELECT count(*) FROM validation_in) - count(*) AS unchanged
FROM upserted;

-- Every copied row must now be in orchestrator.validation exactly as exported.
DO $$
DECLARE copied bigint; matching bigint;
BEGIN
  SELECT count(*) INTO copied FROM validation_in;
  SELECT count(*) INTO matching
  FROM validation_in i JOIN orchestrator.validation v USING (key)
  WHERE (i.source_id, i.installation_key, i.notification_emails, i.status, i.file_format,
         i.username, i.file, i.file_size, i.clb_dataset_key, i.clb_validation_message,
         i.dataset, i.metrics, i.created, i.modified, i.deleted)
        IS NOT DISTINCT FROM
        (v.source_id, v.installation_key, v.notification_emails, v.status, v.file_format,
         v.username, v.file, v.file_size, v.clb_dataset_key, v.clb_validation_message,
         v.dataset, v.metrics, v.created, v.modified, v.deleted);
  IF matching <> copied THEN
    RAISE EXCEPTION 'only % of % copied rows match their source; rolled back', matching, copied;
  END IF;
  RAISE NOTICE 'checked: all % copied rows match their source', copied;
END $$;

-- Nothing hard-deletes validations on either side, so the totals must match. If they don't, the
-- incremental export missed rows (run with --full), or orchestrator.validation has rows of its own.
SELECT count(*) AS rows_now FROM orchestrator.validation \gset
SELECT :rows_now = :source_rows AS counts_match \gset
\if :counts_match
  \echo 'checked: orchestrator.validation has' :rows_now 'rows, as many as the validator database'
\else
  \echo 'orchestrator.validation has' :rows_now 'rows, the validator database' :source_rows
  DO $$ BEGIN
    RAISE EXCEPTION 'row counts differ; rolled back (try --full, see validator-ws-data.md)';
  END $$;
\endif
:end;
SQL

if [ "$DRY_RUN" = 1 ]; then echo "Dry run: rolled back."; else echo "Committed."; fi
