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

import org.gbif.orchestrator.ws.support.TestBeans;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@Import(TestBeans.class)
class OpenApiTest {

  @Autowired MockMvc mvc;

  /** Behind a proxy prefix, "Try it out" targets the proxy's URL, not production. */
  @Test
  void theServerIsTheForwardedUrl() throws Exception {
    mvc.perform(
            get("/v3/api-docs")
                .header("X-Forwarded-Proto", "https")
                .header("X-Forwarded-Host", "api.gbif-dev.org")
                .header("X-Forwarded-Prefix", "/v1/orchestrator"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.servers[0].url").value("https://api.gbif-dev.org/v1/orchestrator"))
        .andExpect(jsonPath("$.servers[*].url").value(org.hamcrest.Matchers.not(hasItem("https://api.gbif.org/v1/"))))
        .andExpect(jsonPath("$.paths['/validation/{key}']").exists());
  }

  @Test
  void theRootRedirectsToTheDocumentationUnderThePrefix() throws Exception {
    mvc.perform(get("/").header("X-Forwarded-Prefix", "/v1/orchestrator"))
        .andExpect(status().is3xxRedirection())
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern(
                "**/v1/orchestrator/swagger-ui/index.html"));
  }

  @Test
  void theSwaggerConfigPointsAtThePrefixedSpec() throws Exception {
    mvc.perform(get("/v3/api-docs/swagger-config").header("X-Forwarded-Prefix", "/v1/orchestrator"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.url").value("/v1/orchestrator/v3/api-docs"));
  }
}
