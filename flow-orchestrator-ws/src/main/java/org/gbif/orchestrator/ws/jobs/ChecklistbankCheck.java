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

import java.util.UUID;

/**
 * The result of checking one validation's ChecklistBank import on request.
 *
 * @param key the validation
 * @param clbDatasetKey its ChecklistBank dataset
 * @param importStatus ChecklistBank's status of the latest import, or null if there is none yet
 * @param handedOver true if the import was handed to the checklist validator (the import has ended)
 */
public record ChecklistbankCheck(
    UUID key, Integer clbDatasetKey, String importStatus, boolean handedOver) {}
