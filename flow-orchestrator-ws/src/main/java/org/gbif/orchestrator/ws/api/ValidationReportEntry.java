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

import java.util.Date;

import io.swagger.v3.oas.annotations.media.Schema;

/** A report stored for a validation, without its content. */
@Schema(
    description =
        "A report produced by a step of the validation's workflow. Fetch its content with"
            + " GET /validation/{key}/validationreport/{attempt}/{reportType}.")
public record ValidationReportEntry(
    @Schema(
            description =
                "Type of the report, for example DWCDP_ANALYSIS, ARCHIVE_VALIDATION, CHECKLIST,"
                    + " IDENTIFIERS, DWCDP_CONVERSION or INTERPRETATION_METRICS. Which types exist"
                    + " depends on the file format and on how far the workflow got.",
            example = "DWCDP_ANALYSIS")
        String reportType,
    @Schema(description = "Attempt the report belongs to; validations always have attempt 1.")
        int attempt,
    @Schema(description = "When the report was first stored.") Date created,
    @Schema(description = "When the report was last replaced (a step run again).") Date modified) {}
