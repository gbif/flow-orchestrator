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
package org.gbif.orchestrator.ws.security;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClbCallbackTokenTest {

  private static final UUID KEY = UUID.fromString("673f2308-3501-474f-85d5-a832825bb46c");

  @Test
  void aTokenIsValidOnlyForItsKeyAndSecret() {
    String token = ClbCallbackToken.create(KEY, "secret");

    assertTrue(ClbCallbackToken.isValid(KEY, token, "secret"));
    assertFalse(ClbCallbackToken.isValid(KEY, token, "other"));
    assertFalse(ClbCallbackToken.isValid(UUID.randomUUID(), token, "secret"));
    assertFalse(ClbCallbackToken.isValid(KEY, null, "secret"));
  }

  /** The same value as pipelines' ClbCallbackToken, which signs the URL in the archive validator. */
  @Test
  void theTokenMatchesTheArchiveValidators() {
    assertEquals(PIPELINES_TOKEN, ClbCallbackToken.create(KEY, "secret"));
  }

  private static final String PIPELINES_TOKEN = "YimnnBXQIv5LXQJgEvbYdQ4IkUCe5r0PIHii2Il5v7g";
}
