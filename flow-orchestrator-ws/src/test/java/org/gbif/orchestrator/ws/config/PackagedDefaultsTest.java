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

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.ConfigurableEnvironment;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PackagedDefaultsTest {

  @Configuration
  static class Empty {}

  @TempDir Path dir;

  /** A deployment that replaces the packaged file still gets its defaults, and overrides win. */
  @Test
  void packagedDefaultsSurviveAReplacedConfigLocation() throws Exception {
    Path external = dir.resolve("application.yml");
    Files.writeString(external, "upload:\n  cleanup:\n    interval: PT1M\n");

    SpringApplication app = new SpringApplication(Empty.class);
    app.setWebApplicationType(WebApplicationType.NONE);
    try (ConfigurableApplicationContext context =
        app.run("--spring.config.location=file:" + external)) {
      ConfigurableEnvironment env = context.getEnvironment();
      assertEquals("PT1M", env.getProperty("upload.cleanup.interval"));
      assertEquals("PT5M", env.getProperty("upload.cleanup.maxAge"));
      assertEquals("flow-orchestrator-ws", env.getProperty("spring.application.name"));
      assertEquals(
          "orchestrator-ws.validation.workflow.finished",
          env.getProperty("orchestrator.ws.messaging.workflow-finished-queue"));
    }
  }
}
