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
package org.gbif.orchestrator.api.step;

/**
 * The steps the orchestrator runs. Owned here, so a new step needs a release of this module only,
 * not of gbif-api.
 *
 * <p>The JSON form is the name. Steps the legacy workers also run keep the name of their gbif-api
 * {@code org.gbif.api.model.pipelines.StepType} constant, so messages, stored step rows and the
 * validation responses read as before. Orchestrator-only steps (ChecklistBank, DwC-DP) exist only
 * here. Add a constant only when a workflow uses the step.
 */
public enum StepType {
  VALIDATOR_UPLOAD_ARCHIVE,
  VALIDATOR_VALIDATE_ARCHIVE,
  VALIDATOR_CHECKLISTBANK,
  VALIDATOR_DWCA_TO_VERBATIM,
  VALIDATOR_VERBATIM_TO_INTERPRETED,
  VALIDATOR_VERBATIM_TO_IDENTIFIER,
  VALIDATOR_COLLECT_METRICS,
  VALIDATOR_VALIDATE_DWCDP,
  VALIDATOR_DWCDP_STAGE,
  VALIDATOR_DWCDP_TO_VERBATIM
}
