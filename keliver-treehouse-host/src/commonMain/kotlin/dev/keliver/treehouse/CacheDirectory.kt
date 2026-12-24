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
 * The directory to use for what an earlier version of the host kept at [from] and this one keeps at [to]: [to], where what was at
 * [from] is moved, once, if [to] is not there yet. A move that fails (a full disk) leaves [from] as it is, and [from] is then the
 * directory of this start; [to] is not made, so the next start tries the move again. No file system error comes out of here: a
 * directory that cannot be made is for its user to report (ZiplineCache then goes without a cache). The move is one rename, so
 * call this before anything in [from] is open.
 */
internal fun directoryMovedOnce(fileSystem: FileSystem, from: Path, to: Path): Path {
  val moves = try {
    !fileSystem.exists(to) && fileSystem.exists(from)
  } catch (_: IOException) {
    false
  }
  try {
    if (moves) {
      to.parent?.let { fileSystem.createDirectories(it) }
      fileSystem.atomicMove(from, to)
    } else {
      fileSystem.createDirectories(to)
    }
  } catch (_: IOException) {
    if (moves) return from
  }
  return to
}
