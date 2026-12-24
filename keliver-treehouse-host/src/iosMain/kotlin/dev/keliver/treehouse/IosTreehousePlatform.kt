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

import app.cash.zipline.loader.LoaderEventListener
import app.cash.zipline.loader.ZiplineCache
import kotlinx.cinterop.ExperimentalForeignApi
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSSearchPathDirectory
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSUserDomainMask

internal class IosTreehousePlatform : TreehousePlatform {
  override fun newCache(
    name: String,
    maxSizeInBytes: Long,
    loaderEventListener: LoaderEventListener,
  ): ZiplineCache = ZiplineCache(
    fileSystem = FileSystem.SYSTEM,
    directory = prepareIosZiplineCacheDirectory(name),
    maxSizeInBytes = maxSizeInBytes,
    loaderEventListener = loaderEventListener,
  )

  override fun newDispatchers(applicationName: String): TreehouseDispatchers =
    IosTreehouseDispatchers(applicationName)

  /**
   * Standard output, as Zipline's own lines on iOS: a simulator's console (`xcrun simctl launch
   * --console-pty`) and Xcode show it. Not `NSLog("%@", line)`, which crashes with a Kotlin string
   * argument (sample/TESTING.md, iOS-#3).
   */
  override fun logDebug(line: String) {
    println(line)
  }
}

/**
 * The on-device Zipline cache directory: `<sandbox>/Library/Application Support/[name]`.
 *
 * Not `Library/Caches`, where it was until 0.5.0: iOS may delete that directory while the app is not running, when the phone is
 * low on storage, and an app opened offline then had no bundle to start from. ZiplineCache prunes itself to its size limit.
 *
 * Do NOT place the cache under [platform.Foundation.NSHomeDirectory] (the app
 * container root) directly: on the **simulator** that path is writable, but on a
 * **physical device** only `Documents/`, `Library/` and `tmp/` under the sandbox are
 * writable. Creating the cache dir at the sandbox root returns
 * `EPERM` (`okio.IOException: Operation not permitted`) and crashes the app at startup.
 * See docs/KNOWN_BUGS.md (U15).
 */
internal fun iosZiplineCacheDirectory(name: String): Path = userDirectory(NSApplicationSupportDirectory) / name

/** Where [iosZiplineCacheDirectory] was until 0.5.0. */
internal fun legacyIosZiplineCacheDirectory(name: String): Path = userDirectory(NSCachesDirectory) / name

/**
 * [iosZiplineCacheDirectory], created and excluded from the user's backups (the bundles come back from the network). An install
 * updated from a version that kept it in `Library/Caches` keeps its bundles: that directory is moved here, once.
 */
internal fun prepareIosZiplineCacheDirectory(name: String): Path {
  val directory = iosZiplineCacheDirectory(name)
  moveDirectoryOnce(FileSystem.SYSTEM, from = legacyIosZiplineCacheDirectory(name), to = directory)
  // Application Support, unlike Caches, may not exist yet.
  FileSystem.SYSTEM.createDirectories(directory)
  excludeFromBackup(directory)
  return directory
}

/** Marks what is at [path] as not to be backed up to iCloud or a computer. */
@OptIn(ExperimentalForeignApi::class)
internal fun excludeFromBackup(path: Path) {
  NSURL.fileURLWithPath(path.toString())
    .setResourceValue(true, forKey = NSURLIsExcludedFromBackupKey, error = null)
}

private fun userDirectory(directory: NSSearchPathDirectory): Path {
  val paths = NSSearchPathForDirectoriesInDomains(
    directory = directory,
    domainMask = NSUserDomainMask,
    expandTilde = true,
  )
  val path = paths.firstOrNull() as? String
    ?: error("could not resolve the user directory $directory")
  return path.toPath()
}
