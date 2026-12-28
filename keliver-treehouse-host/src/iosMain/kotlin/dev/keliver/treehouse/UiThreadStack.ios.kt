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
 * The main thread's stack, read on the main thread (where an app creates its `TreehouseApp`). From another thread it answers the
 * main thread's documented size, 8 MB, which only an app's linker settings change (Kotlin does not expose
 * `pthread_main_thread_np`, and waiting for the main thread from here could block).
 */
@OptIn(ExperimentalForeignApi::class)
internal actual fun uiThreadStackBytes(): Long? =
  if (NSThread.isMainThread) pthread_get_stacksize_np(pthread_self()).toLong() else IOS_MAIN_THREAD_STACK_BYTES

internal const val IOS_MAIN_THREAD_STACK_BYTES: Long = 8L * 1024 * 1024
