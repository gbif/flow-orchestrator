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
package org.gbif.orchestrator.ws.jobs;

import org.gbif.common.messaging.api.messages.PipelinesChecklistValidatorMessage;
import org.gbif.orchestrator.ws.api.Validation;
import org.gbif.orchestrator.ws.api.Validation.Status;
import org.gbif.orchestrator.ws.api.ValidationSearchRequest;
import org.gbif.orchestrator.ws.clb.ChecklistbankClient;
import org.gbif.orchestrator.ws.messaging.ChecklistbankRequest;
import org.gbif.orchestrator.ws.messaging.Messages;
import org.gbif.orchestrator.ws.persistence.ValidationRepository;
import org.gbif.orchestrator.ws.service.ErrorMapper;
import org.gbif.orchestrator.ws.service.ValidationServiceImpl;

import java.time.Clock;
import java.time.Duration;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

/**
 * Safety net for ChecklistBank validations (formerly {@code ClbValidationCleaner}): asks
 * ChecklistBank about validations that have waited longer than {@code clb.cleaner.hoursOld}, in
 * case its callback was lost.
 *
 * <p>An orchestrated wait (the engine's VALIDATOR_CHECKLISTBANK step): the import, whatever its
 * state, goes to the checklist validator like the callback's; the validator evaluates a finished
 * import and fails the step otherwise, and the workflow ends the validation. If ChecklistBank can't
 * be asked, the validation keeps waiting for the next run.
 *
 * <p>Legacy validations (started before Round B): a finished import continues like the callback; a
 * canceled one ends ABORTED; anything else, or an error, ends FAILED.
 *
 * <p>Every due validation is handled (validator-ws only took the first 20 per run).
 *
 * <p>{@link #checkNow} does the same for one validation on request (no waiting time), but hands
 * the import over only once it has ended, so asking early doesn't fail the validation.
 */
@Component
public class ClbValidationPoller {

  private static final Logger LOG = LoggerFactory.getLogger(ClbValidationPoller.class);

  /** ChecklistBank import states after which nothing changes any more. */
  private static final Set<String> ENDED = Set.of("finished", "unchanged", "canceled", "failed");

  private final ValidationRepository validations;
  private final ValidationServiceImpl service;
  private final ChecklistbankClient checklistbank;
  private final Messages messages;
  private final Clock clock;
  private final ErrorMapper errorMapper;
  private final int hoursOld;

  public ClbValidationPoller(
      ValidationRepository validations,
      ValidationServiceImpl service,
      ChecklistbankClient checklistbank,
      Messages messages,
      Clock clock,
      ErrorMapper errorMapper,
      @Value("${clb.cleaner.hoursOld}") int hoursOld) {
    this.validations = validations;
    this.service = service;
    this.checklistbank = checklistbank;
    this.messages = messages;
    this.clock = clock;
    this.errorMapper = errorMapper;
    this.hoursOld = hoursOld;
  }

  /**
   * Asks ChecklistBank about one orchestrated validation that waits for it, and hands an ended
   * import to the checklist validator, as the callback would. A running import is left alone: ask
   * again later. For testing, or when the callback went elsewhere.
   */
  public ChecklistbankCheck checkNow(Validation validation) {
    Optional<ChecklistbankRequest> wait = service.checklistbankWait(validation);
    if (wait.isEmpty() || validation.getClbDatasetKey() == null) {
      throw errorMapper.apply(Validation.ErrorCode.NOT_WAITING_FOR_CHECKLISTBANK);
    }
    Optional<JsonNode> latest = checklistbank.latestImport(validation.getClbDatasetKey());
    String importStatus = latest.map(ChecklistbankClient::status).orElse(null);
    boolean ended = importStatus != null && ENDED.contains(importStatus.toLowerCase(Locale.ROOT));
    if (ended) {
      try {
        service.forwardChecklistImport(validation, wait.get(), latest.get().toString());
      } catch (Exception e) {
        throw new IllegalStateException(
            "Could not hand the ChecklistBank import of " + validation.getKey() + " over", e);
      }
    }
    LOG.info(
        "ChecklistBank check of validation {} on request: import {}, handed over: {}",
        validation.getKey(),
        importStatus,
        ended);
    return new ChecklistbankCheck(
        validation.getKey(), validation.getClbDatasetKey(), importStatus, ended);
  }

  @Scheduled(cron = "${clb.cleaner.cron}")
  @SchedulerLock(name = "clbValidationPoller")
  public void poll() {
    Date createdBefore = Date.from(clock.instant().minus(Duration.ofHours(hoursOld)));
    List<Validation> waiting =
        validations.list(
            null,
            ValidationSearchRequest.builder()
                .status(Set.of(Status.WAITING_FOR_CHECKLISTBANK))
                .toDate(createdBefore)
                .limit(null)
                .build());
    LOG.info(
        "{} validations wait for ChecklistBank since before {}", waiting.size(), createdBefore);
    waiting.stream().filter(v -> v.getClbDatasetKey() != null).forEach(this::check);
  }

  void check(Validation validation) {
    Optional<ChecklistbankRequest> wait = service.checklistbankWait(validation);
    if (wait.isPresent()) {
      try {
        Optional<JsonNode> latest = checklistbank.latestImport(validation.getClbDatasetKey());
        service.forwardChecklistImport(
            validation, wait.get(), latest.map(JsonNode::toString).orElse(null));
      } catch (Exception e) {
        LOG.warn(
            "Could not get or hand over the ChecklistBank import of validation {}, retrying later",
            validation.getKey(),
            e);
      }
      return;
    }
    checkLegacy(validation);
  }

  private void checkLegacy(Validation validation) {
    Status status = Status.FAILED;
    try {
      Optional<JsonNode> latest = checklistbank.latestImport(validation.getClbDatasetKey());
      String importStatus = latest.map(ChecklistbankClient::status).orElse(null);
      if (ChecklistbankClient.FINISHED.equalsIgnoreCase(importStatus)) {
        status = Status.FINISHED;
        // continue the process as the callback would have
        messages.send(
            new PipelinesChecklistValidatorMessage(validation.getKey(), latest.get().toString()));
      } else if (ChecklistbankClient.CANCELED.equalsIgnoreCase(importStatus)) {
        status = Status.ABORTED;
      }
    } catch (Exception e) {
      LOG.warn("Error getting the ChecklistBank import of validation {}", validation.getKey(), e);
    }
    service.updateChecklistValidatorStatus(validation, status);
  }
}
