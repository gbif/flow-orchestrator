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
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Removes what is left in the upload working directory ({@code spring.servlet.multipart.location}):
 * files not modified for {@code upload.cleanup.maxAge}, then folders left empty by that or empty and
 * as old. Uploads normally leave
 * nothing behind (the servlet container deletes the part after the request), but a crash or a
 * stalled upload can. A file being written keeps a fresh modification time.
 *
 * <p>No ShedLock: each instance has its own working directory, so each cleans it.
 */
@Component
public class UploadWorkingDirectoryCleaner {

  private static final Logger LOG = LoggerFactory.getLogger(UploadWorkingDirectoryCleaner.class);

  private final Path directory;
  private final Duration maxAge;
  private final Clock clock;

  public UploadWorkingDirectoryCleaner(
      @Value("${spring.servlet.multipart.location}") String directory,
      @Value("${upload.cleanup.maxAge}") String maxAge,
      Clock clock) {
    this.directory = Paths.get(directory);
    this.maxAge = Duration.parse(maxAge);
    this.clock = clock;
  }

  @Scheduled(
      initialDelayString = "${upload.cleanup.interval}",
      fixedDelayString = "${upload.cleanup.interval}")
  public void clean() {
    if (!Files.isDirectory(directory)) {
      return;
    }
    Instant cutoff = clock.instant().minus(maxAge);
    int[] removed = {0};
    Set<Path> emptied = new HashSet<>();
    try {
      Files.walkFileTree(
          directory,
          new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
              if (attrs.lastModifiedTime().toInstant().isBefore(cutoff)
                  && delete(file, attrs.isDirectory())) {
                removed[0]++;
                emptied.add(file.getParent());
              }
              return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException e) {
              // removed meanwhile (the request finished), or unreadable: leave it
              return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException e) {
              // removing an entry refreshes the folder's time, hence the set
              if (!dir.equals(directory)
                  && isEmpty(dir)
                  && (emptied.contains(dir) || isOlder(dir, cutoff))
                  && delete(dir, true)) {
                emptied.add(dir.getParent());
              }
              return FileVisitResult.CONTINUE;
            }
          });
    } catch (IOException e) {
      LOG.warn("Could not clean the upload working directory {}", directory, e);
      return;
    }
    if (removed[0] > 0) {
      LOG.info(
          "Removed {} files older than {} from the upload working directory {}",
          removed[0],
          maxAge,
          directory);
    }
  }

  private static boolean isEmpty(Path dir) {
    try (var entries = Files.list(dir)) {
      return entries.findAny().isEmpty();
    } catch (IOException e) {
      return false;
    }
  }

  private static boolean isOlder(Path path, Instant cutoff) {
    try {
      return Files.getLastModifiedTime(path).toInstant().isBefore(cutoff);
    } catch (IOException e) {
      return false;
    }
  }

  private static boolean delete(Path path, boolean directory) {
    try {
      Files.delete(path);
      if (!directory) {
        LOG.debug("Removed abandoned upload file {}", path);
      }
      return true;
    } catch (NoSuchFileException e) {
      return false;
    } catch (IOException e) {
      LOG.warn("Could not remove {}", path, e);
      return false;
    }
  }
}
