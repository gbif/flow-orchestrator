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
package org.gbif.orchestrator.ws.api;

import org.gbif.orchestrator.ws.api.Validation.Status;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.extern.jackson.Jacksonized;

@Data
@Builder
@Jacksonized
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Progress and results of a validation.")
public class Metrics {

  @Schema(
      description =
          "Whether the data can be published to GBIF: false when a step rejected it or nothing"
              + " could be indexed.")
  private boolean indexeable;

  @Schema(
      description =
          "The steps of the validation in execution order, starting with VALIDATOR_UPLOAD_ARCHIVE."
              + " Steps not started yet have no status.")
  @Builder.Default
  private List<ValidationStep> stepTypes = new ArrayList<>();

  @Schema(
      description =
          "Per file (core and extensions) counts, terms and issues, from the archive checks,"
              + " ChecklistBank and the interpreted metrics.")
  @JsonProperty("files")
  @Builder.Default
  private List<FileInfo> fileInfos = new ArrayList<>();

  @Schema(description = "Why the validation failed or the data was rejected.")
  private String error;

  @Data
  @Builder
  @Jacksonized
  @NoArgsConstructor
  @AllArgsConstructor
  @Schema(description = "One step of the validation's workflow.")
  public static class ValidationStep implements Comparable<ValidationStep> {

    // Keep stepType as String to prevent a clash between validation-api and gbif-api StepType enums
    @Schema(description = "Step type, for example VALIDATOR_VALIDATE_ARCHIVE.")
    private String stepType;

    @Schema(description = "Status of the step; absent while it has not started.")
    private Status status;

    @Schema(description = "Why the step failed, was skipped or rejected the data.")
    private String message;

    @Schema(description = "Position of the step, from 1.")
    private int executionOrder;

    @Override
    public int compareTo(ValidationStep other) {
      return Integer.compare(this.executionOrder, other.executionOrder);
    }
  }

  @Data
  @Builder
  @Jacksonized
  @NoArgsConstructor
  @AllArgsConstructor
  @ToString
  @Schema(description = "Results for one file of the data (core or extension).")
  public static class FileInfo {
    @Schema(description = "File name inside the archive.")
    private String fileName;

    @Schema(description = "Role of the file: core, extension or metadata.")
    private DwcFileType fileType;

    @Schema(description = "Number of records read.")
    private Long count;

    @Schema(description = "Number of records that would be indexed.")
    private Long indexedCount;

    @Schema(description = "Row type of the file, for example http://rs.tdwg.org/dwc/terms/Occurrence.")
    private String rowType;

    @Builder.Default private List<TermInfo> terms = Collections.emptyList();
    @Builder.Default private List<IssueInfo> issues = Collections.emptyList();
  }

  @Data
  @Builder
  @Jacksonized
  @NoArgsConstructor
  @AllArgsConstructor
  @Schema(description = "Counts for one term of a file.")
  public static class TermInfo {
    private String term;
    private String termGroup;
    private Integer termIndex; // for ordering terms in the same group
    private Long rawIndexed;
    private Long uniqueRawValues;
    private Long interpretedIndexed;
    private Long uniqueInterpretedValues;
    private Map<String, Long> sampleInterpretedValuesMap;
  }

  @Data
  @Builder
  @Jacksonized
  @NoArgsConstructor
  @AllArgsConstructor
  @Schema(description = "One kind of issue found in a file, with a count and samples.")
  public static class IssueInfo {
    private String issue;
    private EvaluationCategory issueCategory;
    private Long count;

    @Builder.Default private List<IssueSample> samples = Collections.emptyList();

    public static IssueInfo create(EvaluationType type) {
      return IssueInfo.builder().issue(type.name()).issueCategory(type.getCategory()).build();
    }

    public static IssueInfo create(EvaluationType type, String dataKey, String dataValue) {
      return IssueInfo.builder()
          .issue(type.name())
          .issueCategory(type.getCategory())
          .samples(
              Collections.singletonList(
                  IssueSample.builder()
                      .relatedData(Collections.singletonMap(dataKey, dataValue))
                      .build()))
          .build();
    }
  }

  @Data
  @Builder
  @Jacksonized
  @NoArgsConstructor
  @AllArgsConstructor
  public static class IssueSample {
    private String recordId;
    private Map<String, String> relatedData = Collections.emptyMap();
  }

  @Override
  public String toString() {
    ObjectMapper objectMapper = new ObjectMapper();
    try {
      return objectMapper.writeValueAsString(this);
    } catch (IOException e) {
      // NOP
    }
    return "";
  }
}
