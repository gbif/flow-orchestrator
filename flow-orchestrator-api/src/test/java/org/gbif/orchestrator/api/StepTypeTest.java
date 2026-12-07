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
package org.gbif.orchestrator.api;

import org.gbif.orchestrator.api.json.OrchestratorJson;
import org.gbif.orchestrator.api.step.StepType;

import java.util.EnumSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.core.JsonProcessingException;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The steps the legacy workers also know keep gbif-api's names, so the step lists in messages and
 * the validation responses are unchanged. The orchestrator-only steps need not exist in gbif-api.
 */
class StepTypeTest {

  /** Run by the orchestrator only; the workers name them by this enum. */
  private static final Set<StepType> ORCHESTRATOR_ONLY =
      EnumSet.of(
          StepType.VALIDATOR_CHECKLISTBANK,
          StepType.VALIDATOR_VALIDATE_DWCDP,
          StepType.VALIDATOR_DWCDP_STAGE,
          StepType.VALIDATOR_DWCDP_TO_VERBATIM);

  @Test
  void sharedStepsHaveTheGbifApiName() {
    for (StepType step : EnumSet.complementOf(EnumSet.copyOf(ORCHESTRATOR_ONLY))) {
      assertEquals(
          step.name(),
          org.gbif.api.model.pipelines.StepType.valueOf(step.name()).name(),
          "gbif-api has no step " + step);
    }
  }

  @Test
  void serializedAsTheName() throws JsonProcessingException {
    for (StepType step : StepType.values()) {
      assertEquals('"' + step.name() + '"', OrchestratorJson.mapper().writeValueAsString(step));
      assertEquals(
          step,
          OrchestratorJson.mapper().readValue('"' + step.name() + '"', StepType.class));
    }
  }
}
