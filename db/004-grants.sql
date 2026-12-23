-- Ownership and access for the orchestrator tables. PostgreSQL only, so kept out of 002/003 (the
-- H2 tests run those); applied by hand per environment after 003, as the orchestrator role (the
-- owner) or an admin. Role names are placeholders: confirm them first.

-- Ownership, in case 002/003 were run by another role (for example an admin), and registry's read
-- access explicitly: the default privileges from 001 only apply to tables the orchestrator role
-- creates itself. Harmless when the orchestrator role created them.
ALTER TABLE orchestrator.workflow_execution OWNER TO orchestrator;
ALTER TABLE orchestrator.step_execution     OWNER TO orchestrator;
ALTER TABLE orchestrator.step_attempt       OWNER TO orchestrator;
ALTER TABLE orchestrator.workflow_command   OWNER TO orchestrator;
ALTER TABLE orchestrator.outbox_message     OWNER TO orchestrator;
ALTER TABLE orchestrator.workflow_report    OWNER TO orchestrator;
ALTER TABLE orchestrator.validation         OWNER TO orchestrator;
ALTER TABLE orchestrator.shedlock           OWNER TO orchestrator;
GRANT SELECT ON ALL TABLES IN SCHEMA orchestrator TO registry;

-- flow-orchestrator-ws.
--
-- The ws writes only the validation tables; it reads workflow state and reports to compose a
-- validation's status. The engine (orchestrator, the owner) and registry (SELECT through the
-- default privileges of 001) need nothing here.

GRANT USAGE ON SCHEMA orchestrator TO orchestrator_ws;

GRANT SELECT, INSERT, UPDATE ON orchestrator.validation TO orchestrator_ws;
GRANT SELECT, INSERT, UPDATE ON orchestrator.shedlock TO orchestrator_ws;

GRANT SELECT ON orchestrator.workflow_execution, orchestrator.step_execution,
  orchestrator.step_attempt, orchestrator.workflow_report TO orchestrator_ws;
