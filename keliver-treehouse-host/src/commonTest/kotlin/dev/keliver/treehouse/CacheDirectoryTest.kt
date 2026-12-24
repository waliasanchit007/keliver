/*
 * Copyright (C) 2026 Keliver contributors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package dev.keliver.treehouse

import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import okio.FileSystem
import okio.Path

/** The bundle cache's one move, when an update of the app keeps it elsewhere (iOS: from Library/Caches to Application Support). */
class CacheDirectoryTest {
  private val fs = FileSystem.SYSTEM
  private val root = FileSystem.SYSTEM_TEMPORARY_DIRECTORY / "keliver-cache-directory-${Random.nextLong().toULong()}"
  private val old = root / "Caches" / "bundles"
  private val new = root / "Application Support" / "bundles"

  @AfterTest fun delete() = fs.deleteRecursively(root, mustExist = false)

  private fun cacheAt(directory: Path, text: String) {
    fs.createDirectories(directory)
    fs.write(directory / "zipline.db") { writeUtf8(text) }
  }

  @Test fun anEarlierVersionsCacheMovesWithItsFiles() {
    cacheAt(old, "the last good bundle")

    assertTrue(moveDirectoryOnce(fs, old, new))

    assertFalse(fs.exists(old))
    assertEquals("the last good bundle", fs.read(new / "zipline.db") { readUtf8() })
  }

  @Test fun aCacheAlreadyInItsPlaceIsNeverReplaced() {
    cacheAt(old, "old")
    cacheAt(new, "new")

    assertFalse(moveDirectoryOnce(fs, old, new))

    assertEquals("new", fs.read(new / "zipline.db") { readUtf8() })
  }

  @Test fun aFreshInstallMovesNothing() {
    assertFalse(moveDirectoryOnce(fs, old, new))
    assertFalse(fs.exists(new))
  }
}
