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

import kotlin.experimental.ExperimentalNativeApi
import kotlinx.cinterop.ExperimentalForeignApi
import platform.posix.pthread_get_stacksize_np
import platform.posix.pthread_self

/**
 * The stack of the thread that runs guests. The system gives memory only to the part that is used, but a used part stays with
 * the thread: a debug guest that once recursed without end can keep up to 62 MiB for as long as its app lives.
 */
@OptIn(ExperimentalNativeApi::class)
internal val iosZiplineThreadStackSize: Int
  get() = if (Platform.isDebugBinary) 64 * 1024 * 1024 else ZIPLINE_THREAD_STACK_SIZE

/** What Zipline leaves of an 8 MiB thread for the host's own calls. */
private const val HOST_STACK_BYTES = 2L * 1024 * 1024

/** Read from the thread itself, so that the engine never counts on stack that is not there. */
@OptIn(ExperimentalForeignApi::class, ExperimentalNativeApi::class)
internal actual fun engineStackBytes(): Long? {
  if (!Platform.isDebugBinary) return null
  val stack = pthread_get_stacksize_np(pthread_self()).toLong()
  return if (stack > ZIPLINE_THREAD_STACK_SIZE) stack - HOST_STACK_BYTES else null
}
