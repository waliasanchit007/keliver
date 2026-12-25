/*
 * Copyright (C) 2023 Square, Inc.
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
import kotlinx.cinterop.ExperimentalForeignApi
import okio.FileSystem
import okio.ForwardingFileSystem
import okio.IOException
import okio.Path
import okio.Path.Companion.toPath
import platform.Foundation.NSHomeDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey

/**
 * Where the iOS Zipline cache lives: `Library/Application Support`, which iOS never deletes (it may
 * delete `Library/Caches` while the app is not running, and an offline start then had no bundle),
 * and never directly at the sandbox root (docs/KNOWN_BUGS.md, U15).
 *
 * NOTE: U15's crash (`EPERM` on `createDirectory`) only reproduces on a *physical
 * device* — the simulator's sandbox root is writable, so the writability check below
 * can't fail there. The structural assertions DO fail on the old code, which is the
 * regression we can guard in CI.
 */
class IosTreehousePlatformTest {
  private val fs = FileSystem.SYSTEM
  private val name = "keliver-cache-test-${Random.nextLong().toULong()}"

  @AfterTest fun delete() {
    fs.deleteRecursively(iosZiplineCacheDirectory(name), mustExist = false)
    fs.deleteRecursively(legacyIosZiplineCacheDirectory(name), mustExist = false)
  }

  @Test
  fun cacheDirectoryIsUnderApplicationSupport() {
    val path = iosZiplineCacheDirectory(name).toString()
    assertTrue("Library/Application Support/" in path, "cache dir should be under Application Support: $path")
    assertTrue(path.endsWith(name), "cache dir should end with the cache name: $path")
  }

  @Test
  fun cacheDirectoryIsNotTheSandboxRoot() {
    val dir = iosZiplineCacheDirectory(name)
    val home = NSHomeDirectory().toPath()
    // The old bug placed the cache directly at <home>/<name>; the fix nests it deeper.
    assertTrue(
      dir.parent != home,
      "cache dir must not sit directly under the sandbox root ($home): $dir",
    )
  }

  @OptIn(ExperimentalForeignApi::class)
  @Test
  fun thePreparedDirectoryIsWritableAndExcludedFromBackup() {
    val dir = prepareIosZiplineCacheDirectory(name)
    val probe = dir / "probe.txt"
    fs.write(probe) { writeUtf8("ok") }
    assertTrue(fs.exists(probe))
    val values = NSURL.fileURLWithPath(dir.toString())
      .resourceValuesForKeys(listOf(NSURLIsExcludedFromBackupKey), error = null)
    assertEquals<Any?>(true, values?.get(NSURLIsExcludedFromBackupKey))
  }

  @Test
  fun anUpdatedInstallKeepsTheBundlesItHadInCaches() {
    val old = legacyIosZiplineCacheDirectory(name)
    fs.createDirectories(old)
    fs.write(old / "zipline.db") { writeUtf8("the last good bundle") }

    val dir = prepareIosZiplineCacheDirectory(name)

    assertEquals("the last good bundle", fs.read(dir / "zipline.db") { readUtf8() })
    assertFalse(fs.exists(old))
    // The next start moves nothing and keeps what is there.
    assertEquals(dir, prepareIosZiplineCacheDirectory(name))
    assertTrue(fs.exists(dir / "zipline.db"))
  }

  @Test
  fun aStartThatCannotMoveTheBundlesUsesThemWhereTheyAre() {
    val old = legacyIosZiplineCacheDirectory(name)
    fs.createDirectories(old)
    val noMove = object : ForwardingFileSystem(fs) {
      override fun atomicMove(source: Path, target: Path): Unit = throw IOException("No space left on device")
    }

    assertEquals(old, prepareIosZiplineCacheDirectory(name, noMove))
    assertEquals(iosZiplineCacheDirectory(name), prepareIosZiplineCacheDirectory(name))
  }
}
