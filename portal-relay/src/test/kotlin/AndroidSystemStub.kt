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
package android.system

import java.io.IOException

/** What the Android host's AndroidSqlHost.kt, compiled into these tests, takes from android.system: it opens and syncs a folder. */
internal class ErrnoException(val errno: Int) : IOException()

internal object OsConstants {
  const val O_RDONLY: Int = 0

  fun errnoName(errno: Int): String = "errno $errno"
}

@Suppress("UNUSED_PARAMETER")
internal object Os {
  fun open(path: String, flags: Int, mode: Int): Unit = Unit

  fun fsync(opened: Unit): Unit = Unit

  fun close(opened: Unit): Unit = Unit
}
