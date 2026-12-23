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
package org.gbif.orchestrator.ws.resource;

import org.gbif.api.model.common.paging.PagingResponse;
import org.gbif.api.model.registry.Dataset;
import org.gbif.orchestrator.ws.api.Validation;
import org.gbif.orchestrator.ws.api.ValidationReportEntry;
import org.gbif.orchestrator.ws.api.ValidationRequest;
import org.gbif.orchestrator.ws.api.ValidationSearchRequest;
import org.gbif.orchestrator.ws.jobs.ChecklistbankCheck;
import org.gbif.orchestrator.ws.jobs.ClbValidationPoller;
import org.gbif.orchestrator.ws.persistence.WorkflowReader;
import org.gbif.orchestrator.ws.security.ClbCallbackToken;
import org.gbif.orchestrator.ws.service.ErrorMapper;
import org.gbif.orchestrator.ws.service.ValidationServiceImpl;

import java.util.List;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.annotation.Secured;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import com.fasterxml.jackson.databind.JsonNode;

import io.swagger.v3.oas.annotations.Hidden;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.PostConstruct;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import static org.gbif.ws.security.UserRoles.ADMIN_ROLE;
import static org.gbif.ws.security.UserRoles.APP_ROLE;
import static org.gbif.ws.security.UserRoles.IPT_ROLE;
import static org.gbif.ws.security.UserRoles.USER_ROLE;

/**
 * Validation resource services, it allows validating files (synchronous) and url (asynchronously).
 * Additional it provides services to list and retrieve validations statuses.
 */
@Tag(
    name = "Validation",
    description =
        "Operations for submitting files/URLs for validation and managing validation jobs")
@Slf4j
@RestController
@RequestMapping(value = "validation", produces = MediaType.APPLICATION_JSON_VALUE)
@RequiredArgsConstructor
public class ValidationResource {

  private final ValidationServiceImpl validationService;
  private final WorkflowReader workflowReader;
  private final ClbValidationPoller clbPoller;

  private final ErrorMapper errorMapper;

  /** Authenticates ChecklistBank callbacks; the archive validator's --clb-callback-secret. */
  @Value("${clb.callback.secret:}")
  private String clbCallbackSecret;

  @PostConstruct
  void warnIfCallbackIsUnauthenticated() {
    if (clbCallbackSecret == null || clbCallbackSecret.isEmpty()) {
      log.warn("clb.callback.secret is not set, ChecklistBank callbacks are not authenticated");
    }
  }

  /** Uploads a file and starts the validation process. */
  @Secured({USER_ROLE, APP_ROLE, IPT_ROLE, ADMIN_ROLE})
  @Operation(
      summary = "Upload a file and start validation",
      description = "Uploads a file and starts synchronous validation.")
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "Validation started",
        content = @Content(schema = @Schema(implementation = Validation.class))),
    @ApiResponse(responseCode = "400", description = "Invalid request")
  })
  @PostMapping(consumes = {MediaType.MULTIPART_FORM_DATA_VALUE})
  public Validation submitFile(
      @Parameter(description = "File to validate") @RequestParam("file") MultipartFile file,
      @Valid ValidationRequest validationRequest) {
    return validationService.validateFile(file, validationRequest);
  }

  /** Asynchronously downloads a file from a URL and starts the validation process. */
  @Secured({USER_ROLE, APP_ROLE, IPT_ROLE, ADMIN_ROLE})
  @Operation(
      summary = "Submit a URL for validation",
      description = "Asynchronously downloads a file from the provided URL and starts validation.")
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "Validation job accepted",
        content = @Content(schema = @Schema(implementation = Validation.class))),
    @ApiResponse(responseCode = "400", description = "Invalid URL or request")
  })
  @PostMapping(
      path = "/url",
      consumes = {MediaType.MULTIPART_FORM_DATA_VALUE})
  public Validation submitUrl(
      @Parameter(description = "URL of the file to validate") @RequestParam("fileUrl")
          String fileURL,
      @Valid ValidationRequest validationRequest) {
    return validationService.validateFileFromUrl(fileURL, validationRequest);
  }

  /** Gets the detail of Validation. */
  @Secured({USER_ROLE, APP_ROLE, IPT_ROLE, ADMIN_ROLE})
  @Operation(
      summary = "Get validation details",
      description =
          "Returns the validation with its current status and metrics. Poll this while the"
              + " validation runs: metrics.stepTypes shows each step's progress. Once it has"
              + " finished, metrics holds the results (files, indexeable, error). The full reports"
              + " the steps produced, such as the DwC-DP analysis, are listed by"
              + " GET /validation/{key}/validationreport/1.")
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "Validation found",
        content = @Content(schema = @Schema(implementation = Validation.class))),
    @ApiResponse(responseCode = "404", description = "Validation not found")
  })
  @GetMapping(path = "/{key}")
  public Validation get(@Parameter(description = "Validation key") @PathVariable("key") UUID key) {
    return validationService.get(key);
  }

  /** Cancels a Validation. */
  @Secured({USER_ROLE, APP_ROLE, IPT_ROLE, ADMIN_ROLE})
  @Operation(
      summary = "Cancel validation",
      description = "Cancel a running or queued validation job.")
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "Validation cancelled",
        content = @Content(schema = @Schema(implementation = Validation.class))),
    @ApiResponse(responseCode = "404", description = "Validation not found")
  })
  @PutMapping(path = "/{key}/cancel")
  public Validation cancel(
      @Parameter(description = "Validation key") @PathVariable("key") UUID key) {
    return validationService.cancel(key);
  }

  /** Deletes a Validation. */
  @Secured({USER_ROLE, APP_ROLE, IPT_ROLE, ADMIN_ROLE})
  @Operation(
      summary = "Delete validation",
      description = "Delete a validation job and its results.")
  @ApiResponses({
    @ApiResponse(responseCode = "204", description = "Validation deleted"),
    @ApiResponse(responseCode = "404", description = "Validation not found")
  })
  @DeleteMapping(path = "/{key}")
  public void delete(@Parameter(description = "Validation key") @PathVariable("key") UUID key) {
    validationService.delete(key);
  }

  /** Updates the detail of Validation. */
  @Secured({USER_ROLE, APP_ROLE, IPT_ROLE, ADMIN_ROLE})
  @Operation(summary = "Update validation", description = "Update the details of a validation job.")
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "Validation updated",
        content = @Content(schema = @Schema(implementation = Validation.class))),
    @ApiResponse(responseCode = "400", description = "Invalid request"),
    @ApiResponse(responseCode = "404", description = "Validation not found")
  })
  @PutMapping(
      path = "/{key}",
      consumes = {MediaType.APPLICATION_JSON_VALUE})
  public Validation update(
      @Parameter(description = "Validation key") @PathVariable("key") UUID key,
      @RequestBody @Valid @NotNull Validation validation) {
    if (!key.equals(validation.getKey())) {
      throw errorMapper.apply(Validation.ErrorCode.WRONG_KEY_IN_REQUEST);
    }
    return validationService.update(validation);
  }

  /** Get EML data */
  @Secured({USER_ROLE, APP_ROLE, IPT_ROLE, ADMIN_ROLE})
  @Operation(
      summary = "Get EML data",
      description = "Return EML (metadata) for a validation's dataset.")
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "EML returned",
        content = @Content(schema = @Schema(implementation = Dataset.class))),
    @ApiResponse(responseCode = "404", description = "Dataset not found")
  })
  @GetMapping(path = "/{key}/eml")
  public Dataset getEml(@Parameter(description = "Validation key") @PathVariable("key") UUID key) {
    return validationService.getDataset(key);
  }

  /** Lists the validations of a user. */
  @Secured({USER_ROLE, APP_ROLE, IPT_ROLE, ADMIN_ROLE})
  @Operation(
      summary = "List validations",
      description = "List validations for the current user with paging and filters.")
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "List returned",
        content = @Content(schema = @Schema(implementation = PagingResponse.class)))
  })
  @GetMapping
  public PagingResponse<Validation> list(@Valid ValidationSearchRequest validationSearchRequest) {
    return validationService.list(validationSearchRequest);
  }

  /** Returns list of validations running for more than specified time in min. */
  @Secured({ADMIN_ROLE})
  @Operation(
      summary = "Get long-running validations",
      description =
          "Returns list of validation keys running longer than the specified minutes (admin only).")
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "List returned",
        content = @Content(schema = @Schema(implementation = UUID.class)))
  })
  @GetMapping(path = "/running")
  public List<UUID> getRunningValidations(
      @Parameter(description = "Minimum running time in minutes") @RequestParam("min") int min) {
    return validationService.getRunningValidations(min);
  }

  /**
   * Asks ChecklistBank now whether the validation's import has ended, instead of waiting for its
   * callback or the hourly poller. An ended import continues the validation.
   */
  @Secured({USER_ROLE, APP_ROLE, IPT_ROLE, ADMIN_ROLE})
  @Operation(
      summary = "Check ChecklistBank now",
      description =
          "For a validation waiting for ChecklistBank: asks ChecklistBank for the import's status"
              + " and, if the import has ended, continues the validation as ChecklistBank's"
              + " callback would. Owner or admin only.")
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "Checked; handedOver tells whether the validation continued",
        content = @Content(schema = @Schema(implementation = ChecklistbankCheck.class))),
    @ApiResponse(responseCode = "403", description = "Not the owner or an admin"),
    @ApiResponse(responseCode = "404", description = "Validation not found"),
    @ApiResponse(responseCode = "409", description = "Not waiting for ChecklistBank")
  })
  @PutMapping(path = "/{key}/checklistbank")
  public ChecklistbankCheck checkChecklistbank(
      @Parameter(description = "Validation key") @PathVariable("key") UUID key) {
    return clbPoller.checkNow(validationService.modifiable(key));
  }

  /** ChecklistBank callback without a token, only accepted while no callback secret is set. */
  @Hidden
  @PostMapping(
      path = "/clbValidationCallback/{validationKey}",
      consumes = MediaType.APPLICATION_JSON_VALUE)
  public void clbValidationCallback(
      @PathVariable("validationKey") UUID validationKey,
      @RequestBody(required = false) JsonNode clbDatasetImport) {
    clbValidationCallback(validationKey, null, clbDatasetImport);
  }

  /** ChecklistBank callback; the token authenticates it (see {@link ClbCallbackToken}). */
  @Hidden
  @PostMapping(
      path = "/clbValidationCallback/{validationKey}/{token}",
      consumes = MediaType.APPLICATION_JSON_VALUE)
  public void clbValidationCallback(
      @PathVariable("validationKey") UUID validationKey,
      @PathVariable("token") String token,
      @RequestBody(required = false) JsonNode clbDatasetImport) {
    if (clbCallbackSecret != null
        && !clbCallbackSecret.isEmpty()
        && !ClbCallbackToken.isValid(validationKey, token, clbCallbackSecret)) {
      log.warn("Rejected ChecklistBank callback for validation {}", validationKey);
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Invalid callback token");
    }
    log.info(
        "ClbValidationCallback import received for validation {}: {} ",
        validationKey,
        clbDatasetImport);
    validationService.validateChecklistResults(validationKey, clbDatasetImport);
  }

  /** The reports stored for an attempt of the validation, without their content. */
  @Secured({USER_ROLE, APP_ROLE, IPT_ROLE, ADMIN_ROLE})
  @Operation(
      summary = "List the reports of a validation",
      description =
          "Lists the reports the steps of the validation's workflow have produced so far, by"
              + " report type, without their content. Which reports exist depends on the file"
              + " format and on how far the workflow got, for example DWCDP_ANALYSIS for a DwC-DP"
              + " once its analysis ran, ARCHIVE_VALIDATION for a DwC-A, CHECKLIST for a"
              + " checklist and INTERPRETATION_METRICS once metrics were collected. Fetch one with"
              + " GET /validation/{key}/validationreport/{attempt}/{reportType}. An unknown"
              + " validation or attempt gives an empty list.")
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "The reports, ordered by report type; empty if there are none (yet)",
        content =
            @Content(
                array = @ArraySchema(schema = @Schema(implementation = ValidationReportEntry.class))))
  })
  @GetMapping(path = "{key}/validationreport/{attempt}")
  public List<ValidationReportEntry> listValidationReports(
      @Parameter(description = "Validation key") @PathVariable("key") UUID key,
      @Parameter(description = "Attempt; validations always have attempt 1", example = "1")
          @PathVariable("attempt")
          int attempt) {
    return workflowReader.reports(key, attempt);
  }

  /**
   * A report of the validation's workflow (for example DWCDP_ANALYSIS or INTERPRETATION_METRICS),
   * as stored by the orchestrator. The former PUT counterpart is gone: reports come from the steps.
   */
  @Secured({USER_ROLE, APP_ROLE, IPT_ROLE, ADMIN_ROLE})
  @Operation(
      summary = "Get a report of a validation",
      description =
          "Returns one report of the validation's workflow as the step produced it (JSON). The"
              + " report types of a validation are listed by"
              + " GET /validation/{key}/validationreport/{attempt}. DWCDP_ANALYSIS is the DwC-DP"
              + " analyser's full result (validity and per-resource results); the other reports"
              + " are what the validation's metrics are composed from.")
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "The report",
        content =
            @Content(
                mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(type = "object"))),
    @ApiResponse(
        responseCode = "404",
        description = "No report of that type for this validation and attempt")
  })
  @GetMapping(path = "{key}/validationreport/{attempt}/{reportType}")
  public String getValidationReport(
      @Parameter(description = "Validation key") @PathVariable("key") UUID key,
      @Parameter(description = "Attempt; validations always have attempt 1", example = "1")
          @PathVariable("attempt")
          int attempt,
      @Parameter(description = "Report type, as listed for the validation", example = "DWCDP_ANALYSIS")
          @PathVariable("reportType")
          String reportType) {
    return workflowReader
        .report(key, attempt, reportType)
        .orElseThrow(() -> errorMapper.apply(Validation.ErrorCode.NOT_FOUND));
  }
}
