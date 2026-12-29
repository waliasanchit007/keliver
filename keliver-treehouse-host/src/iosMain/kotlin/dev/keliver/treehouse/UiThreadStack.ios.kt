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

import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSThread
import platform.posix.pthread_get_stacksize_np
import platform.posix.pthread_self

/**
 * The main thread's stack, read on the main thread: 1,032,192 bytes on an iPhone by default, 8,388,608 when the app is linked with
 * `-Wl,-stack_size,0x800000`, 8,372,224 on the simulator. `getrlimit(RLIMIT_STACK)` answers 1,032,192 in both phone builds, so it
 * does not say. From another thread null: nothing is guessed.
 */
@OptIn(ExperimentalForeignApi::class)
internal actual fun uiThreadStackBytes(): Long? =
  if (NSThread.isMainThread) pthread_get_stacksize_np(pthread_self()).toLong() else null
