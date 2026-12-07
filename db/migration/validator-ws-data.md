# One-off: validator-ws data into the orchestrator schema

Round A replaces validator-ws with `flow-orchestrator-ws`. validator-ws has its own database
(`validation.datasource.*`); its rows are copied once per environment into the registry
database's `orchestrator` schema. Nothing here runs automatically.

**Before:** `db/001`–`004` are applied in the registry database (`004` with the real role names).

## Order

1. **Stop validator-ws.** Running validations are not lost. Their workers keep calling
   `/validation` through the gateway, and those calls fail until step 4, so do steps 1–4 quickly
   or when nothing is running:

   ```sql
   -- validator database
   SELECT count(*) FROM validation
   WHERE deleted IS NULL
     AND status IN ('DOWNLOADING','SUBMITTED','RUNNING','QUEUED','WAITING_FOR_CHECKLISTBANK');
   ```

2. **Copy `validation`** with `validator-ws-data.sh`. It is a dump and load through the machine
   that runs it, not a database-to-database copy:

   1. A `\copy (SELECT …) TO` on the validator database writes every `validation` row to a CSV
      in a temporary directory on that machine. The SELECT converts the types on the way out:
      enums become text, `notification_emails` (`text[]`) becomes a JSON array, and the json
      columns become text.
   2. In one transaction on the registry database, a `\copy … FROM` loads that CSV into a temp
      table shaped like `orchestrator.validation`. An `INSERT … ON CONFLICT (key) DO UPDATE` then
      upserts it into `orchestrator.validation` and prints how many rows were inserted and how
      many updated.
   3. Still in that transaction, every row of the temp table is compared column by column with
      `orchestrator.validation`. If any differs, it rolls back. Otherwise it commits (with
      `--dry-run`, it always rolls back).
   4. The CSV is deleted when the script exits.

   No extension (`dblink`, `postgres_fdw`) or server file access is needed, and the databases
   don't have to be on the same server. Both connections use ordinary client roles: one that can
   read `validation`, and the orchestrator role for the registry side.

   Because existing keys are overwritten, the script can be re-run. Do a `--dry-run` first, or
   copy once early while validator-ws still runs and again at the cutover. Never run it after
   step 4.

   ```bash
   db/migration/validator-ws-data.sh --dry-run \
     "host=<validator-db-host> dbname=<validator-db> user=<validator-user>" \
     "host=<registry-db-host> dbname=<registry-db> user=orchestrator"
   ```

   Then run the same command without `--dry-run`. psql asks for the passwords (or uses `~/.pgpass`).

3. **`validation_report`:** nothing to do. The table only existed on an unreleased pipelines
   branch, so a released validator-ws database doesn't have it. The script stops if it finds one
   with rows. Copy those by hand into `orchestrator.workflow_report` (validation key as
   `dataset_key`, report text cast to jsonb).

4. **Start `flow-orchestrator-ws` and point the gateway's `/v1/validation*` route at it.** The
   paths are unchanged, so the data-validator UI and the legacy workers need no change.

5. **Check:** the row counts match in both databases, and `GET /v1/validation/{key}` returns an
   old validation unchanged.

Keep the validator database until Round B has run in that environment. Then it can be dropped.
