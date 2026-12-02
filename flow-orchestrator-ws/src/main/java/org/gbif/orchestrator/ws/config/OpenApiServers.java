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
package org.gbif.orchestrator.ws.config;

import java.util.List;

import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.swagger.v3.oas.models.servers.Server;

/**
 * The server of the OpenAPI documentation: {@code openapi.serverUrl} when set, otherwise the URL
 * the documentation was requested through (springdoc's default, which honours forwarded headers).
 */
@Configuration
public class OpenApiServers {

  @Bean
  public OpenApiCustomizer configuredServer(@Value("${openapi.serverUrl:}") String serverUrl) {
    return openApi -> {
      if (serverUrl != null && !serverUrl.isBlank()) {
        openApi.setServers(List.of(new Server().url(serverUrl)));
      }
    };
  }
}
