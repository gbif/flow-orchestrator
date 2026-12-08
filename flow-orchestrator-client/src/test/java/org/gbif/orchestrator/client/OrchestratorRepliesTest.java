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
package org.gbif.orchestrator.client;

import org.gbif.common.messaging.api.MessagePublisher;
import org.gbif.common.messaging.api.messages.PipelinesVerbatimMessage;
import org.gbif.orchestrator.api.json.OrchestratorJson;
import org.gbif.orchestrator.api.step.Outcome;
import org.gbif.orchestrator.api.step.StepCompleted;
import org.gbif.orchestrator.api.step.StepHeader;
import org.gbif.orchestrator.api.step.StepType;

import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OrchestratorRepliesTest {

  private static final StepHeader HEADER =
      new StepHeader(
          UUID.fromString("0b6c1b5e-6a4c-4d7e-9a43-6a0f4c1f7d10"),
          UUID.fromString("4f1d1a52-2bd0-4a3c-9a5e-6c1f2d3e4b5a"),
          2,
          StepType.VALIDATOR_VERBATIM_TO_IDENTIFIER,
          1);

  /** Records send(body, exchange, routingKey); any other publisher call fails the test. */
  private static final class Recorder {
    final List<Object[]> sent = new ArrayList<>();

    MessagePublisher publisher() {
      return (MessagePublisher)
          Proxy.newProxyInstance(
              MessagePublisher.class.getClassLoader(),
              new Class<?>[] {MessagePublisher.class},
              (proxy, method, args) -> {
                if (method.getName().equals("send")
                    && args.length == 3
                    && args[1] instanceof String
                    && args[2] instanceof String) {
                  sent.add(args);
                  return null;
                }
                throw new AssertionError("unexpected publisher call: " + method);
              });
    }
  }

  @Test
  void headerIsReadFromThePostalMessage() {
    PipelinesVerbatimMessage message = new PipelinesVerbatimMessage();
    assertTrue(OrchestratorReplies.header(message).isEmpty());

    message.setStepHeader(OrchestratorJson.mapper().convertValue(HEADER, Map.class));
    assertEquals(HEADER, OrchestratorReplies.header(message).orElseThrow());

    message.setStepHeader(Map.of("workflowId", HEADER.workflowId().toString()));
    assertThrows(IllegalArgumentException.class, () -> OrchestratorReplies.header(message));
  }

  @Test
  void sendPublishesToTheCompletionRoutingKeyWithIsoTimestamps() throws Exception {
    Recorder recorder = new Recorder();
    OrchestratorReplies replies =
        new OrchestratorReplies(recorder.publisher(), "orchestrator", "validation.step.completed");
    StepCompleted completed =
        new StepCompleted(
            UUID.randomUUID(),
            HEADER,
            Outcome.SUCCEEDED,
            null,
            Map.of(),
            List.of(),
            Instant.parse("2026-11-18T10:00:00Z"),
            Instant.parse("2026-11-18T10:01:00Z"));

    replies.send(completed);

    assertEquals(1, recorder.sent.size());
    Object[] call = recorder.sent.get(0);
    assertEquals("orchestrator", call[1]);
    assertEquals("validation.step.completed", call[2]);
    JsonNode body = (JsonNode) call[0];
    assertEquals("2026-11-18T10:00:00Z", body.get("startedAt").asText());
    assertEquals("VALIDATOR_VERBATIM_TO_IDENTIFIER", body.path("header").path("stepType").asText());
    assertNull(body.get("diagnostic"));
  }

  @Test
  void sendNeedsACompletionRoutingKey() {
    Recorder recorder = new Recorder();
    OrchestratorReplies replies = new OrchestratorReplies(recorder.publisher(), "orchestrator", " ");

    assertThrows(
        IllegalStateException.class,
        () -> replies.send(OrchestratorReplies.failed(HEADER, Instant.now(), new RuntimeException())));
    assertTrue(recorder.sent.isEmpty());
  }

  @Test
  void failedCarriesTheDiagnostic() {
    StepCompleted completed =
        OrchestratorReplies.failed(
            HEADER, Instant.now(), new IllegalStateException("no dwcdp-stage.yml"));

    assertEquals(Outcome.FAILED, completed.outcome());
    assertEquals("IllegalStateException: no dwcdp-stage.yml", completed.diagnostic());
  }
}
