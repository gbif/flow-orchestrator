# flow-orchestrator

Workflow orchestration service for GBIF validation and ingestion workflows.

The orchestrator owns workflow definitions, execution state and step transitions. It dispatches
work to isolated processing workers over RabbitMQ and interprets their completion messages.
Workers do not manage workflow state.

It runs data validation today: `flow-orchestrator-ws` serves the validation API (formerly
pipelines-validator-ws), and every format it accepts (DwC-A, tabular, spreadsheet, ColDP, DwC-DP)
runs as a workflow of the engine. Ingestion is planned. Design and decisions:
[docs/architecture.md](docs/architecture.md). A local environment on minikube:
[local-test/USAGE.md](local-test/USAGE.md).

## Modules

| Module | Purpose |
|---|---|
| `flow-orchestrator-api` | Message contracts as plain records (commands, step completions, workflow events, report types). Jackson only; gbif-api `provided`. |
| `flow-orchestrator-engine` | Pure Java workflow engine: DAG definitions, join policies, transition decisions. No Spring, DB or messaging. |
| `flow-orchestrator-app` | The engine service (image `flow-orchestrator`): configuration, persistence, command and completion handling, messaging (postal), Actuator. |
| `flow-orchestrator-ws` | The validation web service (image `flow-orchestrator-ws`), formerly pipelines-validator-ws: `/validation` API, uploads, admission, emails, ChecklistBank callback and jobs. Starts workflows with commands; reads their state. |

The database schema `orchestrator` (in the registry database) is defined in [db/](db/) and applied
by hand per environment; [db/migration/](db/migration/) has the one-off copy of validator-ws's
data.

## Build

Requires Java 17 and Maven. gbif-api and postal-service are snapshot versions until their
orchestration changes are released (see `pom.xml`).

```bash
mvn clean verify         # build and run all tests
mvn spotless:apply       # format (CI runs spotless:check)
```

## Running the engine

The runnable artifact is `flow-orchestrator-app/target/flow-orchestrator-app-<version>-shaded.jar`.
It needs the PostgreSQL database with the `orchestrator` schema (the `db/` scripts, applied by
hand), RabbitMQ, an instance domain and a messaging prefix:

```bash
DB_URL=jdbc:postgresql://localhost:5432/registry DB_USERNAME=orchestrator DB_PASSWORD=… \
ORCHESTRATOR_DOMAIN=VALIDATION ORCHESTRATOR_MESSAGING_PREFIX=validation \
RABBIT_HOST=localhost RABBIT_USERNAME=guest RABBIT_PASSWORD=guest \
  java -jar flow-orchestrator-app/target/flow-orchestrator-app-*-shaded.jar
curl localhost:8080/actuator/health
```

## Running the validation web service

`flow-orchestrator-ws/target/flow-orchestrator-ws-<version>-shaded.jar` serves the validation API
(`/validation/...`, the paths of pipelines-validator-ws) on port 8080. It connects to the database
as its own role (it writes only the validation tables), sends commands to the engine, and writes
uploads to the validation store that the processing workers read.

Settings are env vars or Spring properties; the packaged
`flow-orchestrator-ws/src/main/resources/application.yml` has every setting and its default, and
always applies underneath an external configuration. The main ones:

| Setting | Meaning |
|---|---|
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `DB_SCHEMA` | PostgreSQL database and schema (default `orchestrator`). |
| `RABBIT_HOST`, `RABBIT_PORT`, `RABBIT_VHOST`, `RABBIT_USERNAME`, `RABBIT_PASSWORD` | RabbitMQ. |
| `STORE_PATH` | The validation store; each validation's files go to `<store>/<key>/`. Required. |
| `UPLOAD_WORKING_DIRECTORY` | Where uploads are written while they arrive; files older than 5 minutes are removed. |
| `UPLOAD_MAX_SIZE` | Largest upload (default `1GB`). |
| `GBIF_API_URL`, `GBIF_APP_KEY`, `GBIF_APP_SECRET` | GBIF API, for authentication and the user lookup for emails. Required. |
| `GBIF_VALIDATOR_URL` | Base URL of the data validator UI, for the links in emails. Required, no default. |
| `GBIF_SYSTEM_HEALTH_URL` | Status page linked in failure emails (default `https://status.gbif.org/`). |
| `MAIL_HOST`, `MAIL_PORT`, `MAIL_FROM`, `MAIL_BCC` | SMTP and email addresses. |
| `CLB_API_URL`, `CLB_API_USER`, `CLB_API_PASSWORD` | ChecklistBank, for the import status of checklist validations. |
| `CLB_CALLBACK_SECRET` | Optional. Authenticates ChecklistBank's callbacks: the archive validator's `--clb-callback-secret`. Once set, callbacks without a valid token get 403; unset (for now), they are not authenticated, logged as a warning at startup. |
| `OPENAPI_SERVER_URL` | Server URL in the API documentation; default: the URL it is opened through. |

Optional integrations, off unless configured:
- **ZooKeeper service discovery:** with `spring.cloud.zookeeper.enabled`,
  `spring.cloud.zookeeper.discovery.enabled`, `spring.cloud.zookeeper.connect-string` and
  `spring.cloud.zookeeper.discovery.root`, the instance registers as `flow-orchestrator-ws` with
  its host and port, and deregisters on shutdown.
- **Spring Boot Admin:** registers with the server at `spring.boot.admin.client.url`.

## Health, monitoring and API documentation

Both services expose Spring Boot Actuator, without authentication, on the HTTP port (or on
`management.server.port` if set):

| Path | Checks | Use |
|---|---|---|
| `/actuator/health/readiness` | The application has started and accepts requests; no external dependencies | Load balancer probes |
| `/actuator/health/liveness` | The application is alive | Restart decisions |
| `/actuator/health` | Also the database, disk space and (ws) the SMTP server | Monitoring and alerts; a mail outage turns it `DOWN` |
| `/actuator/prometheus`, `/actuator/metrics` | Metrics | Prometheus |

Healthy: HTTP 200 `{"status":"UP"}`; otherwise 503.

A check of the ws's own API without dependencies, always on the HTTP port:
`GET /validation/enumeration/FileFormat` (200).

The ws's API documentation is at `/swagger-ui/index.html` (`/` redirects there) and
`/v3/api-docs`. Behind a reverse proxy it builds its URLs from the `X-Forwarded-Proto`, `-Host`
and `-Prefix` headers; the prefix is the proxy's full path in front of the ws's own paths.

The DwC-DP analysis report (`GET /validation/{key}/validationreport/1/DWCDP_ANALYSIS`), with
example responses for mocking, is described in
[docs/api/dwcdp-analysis-report.md](docs/api/dwcdp-analysis-report.md).

## Docker images

```bash
mvn clean package -DskipTests
build/docker-image.sh docker.gbif.org/flow-orchestrator:<version>                              # engine
build/docker-image.sh docker.gbif.org/flow-orchestrator-ws:<version> '' flow-orchestrator-ws  # ws
```

CI (`Jenkinsfile`) publishes `docker.gbif.org/flow-orchestrator:<version>` and
`docker.gbif.org/flow-orchestrator-ws:<version>`.

## Helm charts

| Chart | Deploys |
|---|---|
| `helm/flow-orchestrator` | The engine. One release per domain, each with its own `orchestrator.domain` and `orchestrator.messagingPrefix`. The default `config` holds the validation workflows (DwC-DP, DwC-A, checklist DwC-A, tabular, spreadsheet, ColDP) and their step routing. |
| `helm/flow-orchestrator-ws` | The validation web service. Mount the shared validation store with `volumes.store`. |

`values.yaml` has neutral defaults only, and `values-local.yaml` the settings for the local minikube
environment. Environment values are kept in the deployment configuration, not in this repository.
Credentials come from a Secret whose keys are the env var names (`secrets.existingSecret`); the
chart refuses to render without one. Probes use Actuator's liveness and readiness groups, and
`config` is mounted as an additional Spring `application.yml`.

```bash
helm upgrade --install flow-orchestrator-validation helm/flow-orchestrator -f <environment values>
helm upgrade --install flow-orchestrator-ws helm/flow-orchestrator-ws -f <environment values>
```

Example environment values: `helm/flow-orchestrator/values-dev.yaml.example` and
`helm/flow-orchestrator-ws/values-dev.yaml.example`. The checklist for deploying to an environment
(builds, database, queues, every service's settings, cut-over and smoke tests) is
[docs/deployment.md](docs/deployment.md).

## Engine configuration

See `flow-orchestrator-app/src/main/resources/application.yml`.

| Setting | Meaning |
|---|---|
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | Registry PostgreSQL database. |
| `orchestrator.domain` (`ORCHESTRATOR_DOMAIN`) | The single domain this instance processes: `VALIDATION` or `INGESTION`. Required. |
| `orchestrator.workflows.<name>` | Workflow definitions: `domain`, `match` (command parameters that select it), `nodes` as a list of `{step, dependencies, join-policy}`. |
| `orchestrator.steps.<StepType>.request` | `exchange` and `routing-key` for each step request. |
| `RABBIT_HOST`, `RABBIT_PORT`, `RABBIT_USERNAME`, `RABBIT_PASSWORD`, `RABBIT_VHOST` | RabbitMQ connection (`orchestrator.rabbitmq.*`). |
| `ORCHESTRATOR_MESSAGING_PREFIX` | Per-instance prefix of queue and routing-key names, for example `validation`. Required (also names the `WorkflowFinished` routing key, which is written to the outbox even without a broker). |
| `ORCHESTRATOR_MESSAGING_ENABLED` | `false` runs without RabbitMQ (nothing is consumed or published). Default `true`. |
| `orchestrator.messaging.*` | Dead-letter exchange, the `commands` and `completions` queues (exchange, routing key, queue, threads) and the `workflow-finished` destination. Defaults in `application.yml`. |
| `orchestrator.relay.*` | Outbox relay: `poll-interval`, `batch-size`, `confirm-timeout`, `max-backoff`. |

Invalid workflow or messaging configuration (cycles, unknown dependencies, identical matches, steps
without routing, missing or empty-prefixed queue names) stops the application at startup. See [docs/architecture.md](docs/architecture.md) §5.
