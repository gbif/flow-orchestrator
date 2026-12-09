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

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Token that authenticates ChecklistBank callbacks: an HMAC of the validation key. The archive
 * validator (pipelines, {@code --clb-callback-secret}) signs the callback URL with the same
 * algorithm as pipelines' {@code org.gbif.validator.api.ClbCallbackToken}, which validator-ws
 * checks.
 */
public final class ClbCallbackToken {

  private static final String ALGORITHM = "HmacSHA256";

  private ClbCallbackToken() {}

  /** Creates the token of a validation key. */
  public static String create(UUID validationKey, String secret) {
    if (secret == null || secret.isEmpty()) {
      throw new IllegalArgumentException("Callback secret is not set");
    }
    try {
      Mac mac = Mac.getInstance(ALGORITHM);
      mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), ALGORITHM));
      byte[] hmac = mac.doFinal(validationKey.toString().getBytes(StandardCharsets.UTF_8));
      return Base64.getUrlEncoder().withoutPadding().encodeToString(hmac);
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    }
  }

  /** True if the token is the token of the validation key. */
  public static boolean isValid(UUID validationKey, String token, String secret) {
    if (token == null || validationKey == null) {
      return false;
    }
    return MessageDigest.isEqual(
        create(validationKey, secret).getBytes(StandardCharsets.UTF_8),
        token.getBytes(StandardCharsets.UTF_8));
  }
}
