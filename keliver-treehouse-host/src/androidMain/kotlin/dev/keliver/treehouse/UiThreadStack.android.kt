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

import android.os.Looper

/**
 * Android has no reliable reading of a thread's stack from Java. The main thread is the process's first thread, whose stack is
 * the process's stack limit: 8 MB (the zygote's), documented here rather than read. Another thread (a UI dispatcher that is not
 * the main thread) has a stack its creator chose, often 1 MB or less: null, the limit of a stack that cannot be read.
 *
 * A local unit test runs on the JVM against the stubs of `android.jar`, where [Looper] throws "not mocked", or answers null with
 * `unitTests.returnDefaultValues`: null as well, as on the JVM. On a device neither happens.
 */
internal actual fun uiThreadStackBytes(): Long? {
  val main = try {
    Looper.getMainLooper()
  } catch (_: RuntimeException) {
    null
  } ?: return null
  return if (Looper.myLooper() === main) ANDROID_MAIN_THREAD_STACK_BYTES else null
}

internal const val ANDROID_MAIN_THREAD_STACK_BYTES: Long = 8L * 1024 * 1024
