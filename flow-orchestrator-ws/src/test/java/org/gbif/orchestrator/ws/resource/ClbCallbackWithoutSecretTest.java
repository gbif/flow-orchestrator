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

import org.gbif.orchestrator.ws.api.FileFormat;
import org.gbif.orchestrator.ws.api.Validation;
import org.gbif.orchestrator.ws.api.Validation.Status;
import org.gbif.orchestrator.ws.persistence.ValidationRepository;
import org.gbif.orchestrator.ws.support.EngineRows;
import org.gbif.orchestrator.ws.support.TestBeans;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Without clb.callback.secret (ChecklistBank's side is not ready for signed URLs everywhere yet),
 * ChecklistBank's callbacks are accepted with or without a token.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.MOCK,
    properties = "clb.callback.secret=")
@AutoConfigureMockMvc
@Import(TestBeans.class)
class ClbCallbackWithoutSecretTest {

  private static final String IMPORT = "{\"datasetKey\":7,\"status\":\"finished\"}";

  @Autowired MockMvc mvc;
  @Autowired ValidationRepository validations;
  @Autowired JdbcClient jdbc;

  @BeforeEach
  void setUp() {
    EngineRows.clear(jdbc);
  }

  @Test
  void anUnsignedCallbackIsAccepted() throws Exception {
    mvc.perform(
            post("/validation/clbValidationCallback/{key}", waiting())
                .contentType(MediaType.APPLICATION_JSON)
                .content(IMPORT))
        .andExpect(status().isNoContent());
  }

  @Test
  void aSignedCallbackIsAcceptedToo() throws Exception {
    mvc.perform(
            post("/validation/clbValidationCallback/{key}/{token}", waiting(), "any-token")
                .contentType(MediaType.APPLICATION_JSON)
                .content(IMPORT))
        .andExpect(status().isNoContent());
  }

  private UUID waiting() {
    UUID key = UUID.randomUUID();
    validations.create(
        Validation.builder()
            .key(key)
            .username("alice")
            .file("data.zip")
            .status(Status.WAITING_FOR_CHECKLISTBANK)
            .fileFormat(FileFormat.COLDP)
            .build());
    return key;
  }
}
