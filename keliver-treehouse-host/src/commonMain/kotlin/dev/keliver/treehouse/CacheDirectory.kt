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

import okio.FileSystem
import okio.IOException
import okio.Path

/**
 * Moves the directory an earlier version of the host kept at [from] to [to], once: nothing happens when there is none, or when
 * [to] is already there (this version's own). One rename, so call it before anything in [from] is open. True if it moved. A move
 * that fails leaves [from] as it is and the host starts with an empty [to], as a fresh install does.
 */
internal fun moveDirectoryOnce(fileSystem: FileSystem, from: Path, to: Path): Boolean {
  if (fileSystem.exists(to) || !fileSystem.exists(from)) return false
  return try {
    to.parent?.let { fileSystem.createDirectories(it) }
    fileSystem.atomicMove(from, to)
    true
  } catch (_: IOException) {
    false
  }
}
