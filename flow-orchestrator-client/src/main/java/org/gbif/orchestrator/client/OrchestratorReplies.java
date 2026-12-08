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
import org.gbif.common.messaging.api.messages.DwcDpStageMessage;
import org.gbif.common.messaging.api.messages.DwcDpToVerbatimMessage;
import org.gbif.common.messaging.api.messages.PipelineBasedMessage;
import org.gbif.common.messaging.api.messages.PipelinesArchiveValidatorMessage;
import org.gbif.common.messaging.api.messages.PipelinesDwcaMessage;
import org.gbif.common.messaging.api.messages.PipelinesInterpretedMessage;
import org.gbif.common.messaging.api.messages.PipelinesVerbatimMessage;
import org.gbif.orchestrator.api.json.OrchestratorJson;
import org.gbif.orchestrator.api.step.Outcome;
import org.gbif.orchestrator.api.step.Report;
import org.gbif.orchestrator.api.step.StepCompleted;
import org.gbif.orchestrator.api.step.StepHeader;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Replies of steps that the flow-orchestrator dispatched. Such a message carries the orchestrator's
 * step header; the worker then reports its result as a {@link StepCompleted} to the orchestrator
 * instead of running its legacy follow-up (status updates, the next step's message).
 *
 * <p>The postal messages carry the header as an untyped map, so postal needs no dependency on
 * flow-orchestrator-api; {@link #header(PipelineBasedMessage)} reads it into a {@link StepHeader}.
 */
public final class OrchestratorReplies {

  private static final Logger LOG = LoggerFactory.getLogger(OrchestratorReplies.class);
  private static final ObjectMapper JSON = OrchestratorJson.mapper();

  private final MessagePublisher publisher;
  private final String exchange;
  private final String completionRoutingKey;

  /**
   * @param publisher postal publisher for the completions
   * @param exchange the orchestrator's exchange, usually {@code orchestrator}
   * @param completionRoutingKey the orchestrator instance's completion routing key, for example
   *     {@code validation.step.completed}. May be unset while the worker gets no orchestrated
   *     steps: only {@link #send} needs it.
   */
  public OrchestratorReplies(
      MessagePublisher publisher, String exchange, String completionRoutingKey) {
    this.publisher = publisher;
    this.exchange = Objects.requireNonNull(exchange, "exchange");
    this.completionRoutingKey = completionRoutingKey;
  }

  /**
   * The step header of a message dispatched by the orchestrator, or empty for any other message.
   *
   * @throws IllegalArgumentException if the header is present but not a valid {@link StepHeader}
   */
  public static Optional<StepHeader> header(PipelineBasedMessage message) {
    return header(rawHeader(message));
  }

  /**
   * A step header as postal messages carry it (an untyped map), or empty for none.
   *
   * @throws IllegalArgumentException if the header is present but not a valid {@link StepHeader}
   */
  public static Optional<StepHeader> header(Map<String, Object> raw) {
    if (raw == null) {
      return Optional.empty();
    }
    try {
      return Optional.of(JSON.convertValue(raw, StepHeader.class));
    } catch (IllegalArgumentException e) {
      throw new IllegalArgumentException("Invalid orchestrator step header: " + raw, e);
    }
  }

  // The postal messages that carry a step header. A message type that gets one is added here.
  private static Map<String, Object> rawHeader(PipelineBasedMessage message) {
    if (message instanceof DwcDpStageMessage m) {
      return m.getStepHeader();
    }
    if (message instanceof DwcDpToVerbatimMessage m) {
      return m.getStepHeader();
    }
    if (message instanceof PipelinesVerbatimMessage m) {
      return m.getStepHeader();
    }
    if (message instanceof PipelinesInterpretedMessage m) {
      return m.getStepHeader();
    }
    if (message instanceof PipelinesArchiveValidatorMessage m) {
      return m.getStepHeader();
    }
    if (message instanceof PipelinesDwcaMessage m) {
      return m.getStepHeader();
    }
    return null;
  }

  /** A successful step, with what it reported. */
  public static StepCompleted succeeded(
      StepHeader header, Instant started, Map<String, String> outputs, List<Report> reports) {
    return new StepCompleted(
        UUID.randomUUID(),
        header,
        Outcome.SUCCEEDED,
        null,
        outputs,
        reports,
        started,
        Instant.now());
  }

  /** A failed step: the diagnostic is the exception's class and message. */
  public static StepCompleted failed(StepHeader header, Instant started, Throwable error) {
    return new StepCompleted(
        UUID.randomUUID(),
        header,
        Outcome.FAILED,
        diagnostic(error),
        Map.of(),
        List.of(),
        started,
        Instant.now());
  }

  /** {@code ExceptionClass: message}, for a failed step's diagnostic. */
  public static String diagnostic(Throwable error) {
    Throwable cause =
        error.getCause() != null && error.getMessage() == null ? error.getCause() : error;
    String message = cause.getMessage();
    return cause.getClass().getSimpleName() + (message == null ? "" : ": " + message);
  }

  /** A report whose content is any JSON-serializable value. */
  public static Report report(String type, Object content) {
    return new Report(type, JSON.valueToTree(content), null);
  }

  /**
   * Sends the completion, serialized with the orchestrator's JSON settings.
   *
   * @throws IllegalStateException if no completion routing key is configured
   */
  public void send(StepCompleted completed) throws IOException {
    if (completionRoutingKey == null || completionRoutingKey.isBlank()) {
      throw new IllegalStateException(
          "The orchestrator completion routing key is not configured; cannot reply to "
              + completed.header());
    }
    JsonNode body = JSON.valueToTree(completed);
    publisher.send(body, exchange, completionRoutingKey);
    LOG.info(
        "Sent {} completion for workflow {} step {} attempt {} to {} / {}",
        completed.outcome(),
        completed.header().workflowId(),
        completed.header().stepType(),
        completed.header().stepAttempt(),
        exchange,
        completionRoutingKey);
  }
}
