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

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

/**
 * Keeps the packaged {@code application.yml} as the lowest-priority defaults, also when a
 * deployment replaces it with {@code spring.config.location}. Every setting then has its packaged
 * default (queue names, multipart limits, jobs, env var placeholders), and an external file only
 * needs what it changes. When the packaged file is loaded normally it is here twice, with the same
 * values.
 */
public class PackagedDefaults implements EnvironmentPostProcessor, Ordered {

  static final String NAME = "flow-orchestrator-ws packaged defaults";
  private static final String RESOURCE = "application.yml";

  @Override
  public void postProcessEnvironment(
      ConfigurableEnvironment environment, SpringApplication application) {
    if (environment.getPropertySources().contains(NAME)) {
      return;
    }
    try {
      List<PropertySource<?>> documents =
          new YamlPropertySourceLoader().load(NAME, new ClassPathResource(RESOURCE));
      for (PropertySource<?> document : documents) {
        environment.getPropertySources().addLast(document);
      }
    } catch (IOException e) {
      throw new UncheckedIOException("Could not read the packaged " + RESOURCE, e);
    }
  }

  @Override
  public int getOrder() {
    return Ordered.LOWEST_PRECEDENCE;
  }
}
