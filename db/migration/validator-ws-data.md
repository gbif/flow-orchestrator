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

   1. It reads the latest `greatest(modified, deleted)` already in `orchestrator.validation` and
      subtracts one hour. That is where this run starts. If the table is empty, or with `--full`,
      it copies everything.
   2. A `\copy (SELECT …) TO` on the validator database writes the `validation` rows created,
      changed or deleted since then to a CSV in a temporary directory on that machine. It writes
      the total row count to a second file. Both come from one snapshot, so validator-ws can keep
      running. The SELECT converts the types on the way out: enums become text,
      `notification_emails` (`text[]`) becomes a JSON array, and the json columns become text.
   3. In one transaction on the registry database, a `\copy … FROM` loads that CSV into a temp
      table shaped like `orchestrator.validation`. An `INSERT … ON CONFLICT (key) DO UPDATE` then
      upserts it into `orchestrator.validation`, skipping rows that are already identical, and
      prints how many were inserted, updated and left unchanged.
   4. Still in that transaction, every row of the temp table is compared column by column with
      `orchestrator.validation`, and the total row count is compared with the validator
      database's. If anything differs, it rolls back. Otherwise it commits (with `--dry-run`, it
      always rolls back).
   5. The temporary files are deleted when the script exits.

   No extension (`dblink`, `postgres_fdw`) or server file access is needed, and the databases
   don't have to be on the same server. Both connections use ordinary client roles: one that can
   read `validation`, and the orchestrator role for the registry side. psql connects to the
   registry database twice (first to find the starting point), so use `~/.pgpass` or expect three
   password prompts.

   **Copy early, then again at the cutover.** The first run copies all the history, years of it
   in production, so do it while validator-ws still runs. Retention never removes rows. It only
   sets `deleted` (the files are gone, but the report still shows), so every row is copied and
   `GET /v1/validation/{key}` keeps working for old keys. Once deleted, a row never changes again.
   The run at the cutover therefore only copies what changed since the previous run: every write
   of validator-ws sets `modified`, except delete, which only sets `deleted`. The hour of overlap
   is there because validator-ws stamps a row with the start of its transaction, so a row can
   commit after a later stamp has already been copied. Rows copied twice are harmless.

   If the count check fails, run again with `--full`. Do a `--dry-run` before each real run.
   Never run it after step 4: it would overwrite what flow-orchestrator-ws has written since, and
   the count check would fail on the new service's rows anyway.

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
