# Changelog

## 0.0.1 (unreleased)

First version. Replaces the `validator-orchestrator` module and `pipelines-validator-ws` of the
pipelines repository.

### Message contracts (`flow-orchestrator-api`)

- Plain records with a stable JSON form: `WorkflowCommand` (`START`, `CANCEL`, …), `StepHeader`,
  `StepCompleted` (outcome `SUCCEEDED`/`FAILED`, diagnostic, outputs, reports), `WorkflowFinished`
  (status, `rejected`, `reason`), `ReportTypes`, `OutputKeys` and the `OrchestratorJson` helper.
  Golden JSON fixtures lock the wire format.

### Engine (`flow-orchestrator-engine`, `flow-orchestrator-app`)

- DAG workflow engine: join policies, `SKIP_FROM` (a step and everything downstream of it), linear
  workflows as `DagDefinition.linear(...)`. On failure, downstream steps end `ABORTED`.
- Workflow definitions in configuration (`orchestrator.workflows`), selected by domain and command
  parameters; per-step request routing. Invalid definitions stop the application at startup.
- One instance per domain (`VALIDATION` or `INGESTION`), with its own messaging prefix.
- Commands and step completions are handled in one transaction each, with optimistic versioning
  and retries on conflict. Stale, redelivered and foreign completions are ignored or refused.
- `CANCEL` ends a running workflow `ABORTED`, including dispatched attempts; later completions are
  ignored.
- Transactional outbox: requests and `WorkflowFinished` are written with the state change and
  published by `OutboxRelay` with broker confirms and back-off. Metrics for the backlog, its oldest
  age and publish failures.
- RabbitMQ listeners for commands and completions, each with a dead-letter queue behind
  `orchestrator.dlx`. `orchestrator.messaging.enabled=false` runs without a broker.
- Per-step requests (`StepRequestFactory`) built from the outputs of finished steps.
- Report interpreters decide on step reports: an invalid DwC-DP analysis, invalid identifiers or a
  fatal archive issue skips the remaining steps and ends the workflow `FINISHED`, rejected, with a
  reason. Reports are stored in `workflow_report`.
- Adapter for the DwC-DP analyser's `DwcDpValidationFinished` message.
- Validation workflows (chart defaults): `validation-dwcdp`, `validation-dwca`,
  `validation-dwca-checklist`, `validation-tabular`, `validation-spreadsheet`, `validation-coldp`,
  including the ChecklistBank step `VALIDATOR_CHECKLISTBANK`.
- Actuator health probes and Prometheus metrics.

### Validation web service (`flow-orchestrator-ws`)

- The `/validation` API of pipelines-validator-ws, with the same paths and JSON: upload or URL
  submission, get, list, cancel, delete, EML, sequence and enumeration endpoints, the ChecklistBank
  callback and validation reports.
- Every accepted format (DwC-A, tabular, spreadsheet, ColDP, DwC-DP) starts a workflow; status and
  metrics are composed from the workflow tables and reports when read.
- Owner, admin and app checks on update, cancel and delete; sanitised upload names.
- DwC-DP uploads keep their folder structure in the validation store; other formats are
  flattened.
- `PUT /validation/{key}/checklistbank` (owner or admin): checks ChecklistBank now for a
  validation waiting for it, and continues it if the import has ended.
- Emails on the first final status, to the notification addresses or the owner. Links:
  `GBIF_VALIDATOR_URL` (no default) and the status page `GBIF_SYSTEM_HEALTH_URL` (default
  `https://status.gbif.org/`).
- Scheduled jobs: ChecklistBank poller and retention under ShedLock; removal of abandoned files
  from the upload working directory (`UPLOAD_CLEANUP_MAX_AGE`, `UPLOAD_CLEANUP_INTERVAL`, default
  5 minutes).
- EML validation with gbif-eml-validation.
- OpenAPI documentation (`/swagger-ui/index.html`, `/v3/api-docs`); honours `X-Forwarded-*`
  headers behind a proxy, or `OPENAPI_SERVER_URL`.
- The packaged `application.yml` always applies as the lowest-priority defaults, so an external
  configuration only needs the settings it changes.
- Optional ZooKeeper service discovery (`spring.cloud.zookeeper.*`) and Spring Boot Admin
  registration (`spring.boot.admin.client.url`); both off unless configured.

### Database

- Schema `orchestrator` in the registry database, defined in `db/` and applied by hand: workflow
  tables, outbox, reports, the validation and ShedLock tables, and grants for the engine, the ws
  and registry (read-only). `db/migration/` has the one-off copy of validator-ws's data.

### Packaging

- Executable jars (classifier `shaded`), Docker images `flow-orchestrator` and
  `flow-orchestrator-ws`, Helm charts for both services, and a local environment on minikube
  (`local-test/`).
