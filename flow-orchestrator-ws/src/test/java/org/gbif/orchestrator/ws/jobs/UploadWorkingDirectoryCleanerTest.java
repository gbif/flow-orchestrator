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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UploadWorkingDirectoryCleanerTest {

  private static final Instant NOW = Instant.parse("2026-11-30T12:00:00Z");

  @TempDir Path dir;

  private UploadWorkingDirectoryCleaner cleaner() {
    return new UploadWorkingDirectoryCleaner(
        dir.toString(), "PT5M", Clock.fixed(NOW, ZoneOffset.UTC));
  }

  private Path file(Path parent, String name, Duration age) throws IOException {
    Path file = Files.writeString(parent.resolve(name), "x");
    Files.setLastModifiedTime(file, FileTime.from(NOW.minus(age)));
    return file;
  }

  @Test
  void removesOnlyFilesOlderThanMaxAge() throws IOException {
    Path old = file(dir, "upload_old.tmp", Duration.ofMinutes(6));
    Path recent = file(dir, "upload_recent.tmp", Duration.ofMinutes(4));

    cleaner().clean();

    assertFalse(Files.exists(old));
    assertTrue(Files.exists(recent));
    assertTrue(Files.isDirectory(dir));
  }

  @Test
  void removesOldFilesInSubfoldersAndThenTheEmptyOldFolders() throws IOException {
    Path abandoned = Files.createDirectory(dir.resolve("abandoned"));
    file(abandoned, "part.tmp", Duration.ofHours(1));
    Path active = Files.createDirectory(dir.resolve("active"));
    Path writing = file(active, "part.tmp", Duration.ofSeconds(10));
    Path recentEmpty = Files.createDirectory(dir.resolve("recent-empty"));
    Files.setLastModifiedTime(recentEmpty, FileTime.from(NOW.minus(Duration.ofMinutes(1))));
    Path oldEmpty = Files.createDirectory(dir.resolve("old-empty"));
    Files.setLastModifiedTime(oldEmpty, FileTime.from(NOW.minus(Duration.ofHours(1))));

    cleaner().clean();

    assertFalse(Files.exists(abandoned));
    assertTrue(Files.exists(writing));
    assertTrue(Files.exists(recentEmpty));
    assertFalse(Files.exists(oldEmpty));
  }

  @Test
  void missingDirectoryIsIgnored() throws IOException {
    Files.delete(dir);

    cleaner().clean();

    assertFalse(Files.exists(dir));
  }
}
