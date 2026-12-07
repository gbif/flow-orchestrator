/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.gbif.orchestrator.app.persistence;

import org.gbif.orchestrator.api.step.StepType;
import org.gbif.orchestrator.engine.WorkflowState.Status;

import java.time.Instant;
import java.util.UUID;

/**
 * A row of {@code step_execution}: the current state of one step in a workflow execution. {@code
 * reason} says, for people, why the step was skipped, aborted or failed.
 */
public record StepExecution(
    UUID workflowExecutionId,
    StepType stepType,
    int stepOrder,
    Status status,
    int currentAttempt,
    Instant modified,
    String reason) {}
