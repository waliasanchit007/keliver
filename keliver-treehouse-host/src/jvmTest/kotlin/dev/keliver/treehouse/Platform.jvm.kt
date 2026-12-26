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

import java.util.concurrent.Executors
import kotlinx.coroutines.CloseableCoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import okio.Path
import okio.Path.Companion.toPath

internal actual fun fixtureGuestDir(): Path =
  checkNotNull(System.getProperty("keliver.fixtureGuestDir")) { "run through Gradle's jvmTest" }.toPath()

/** As AndroidTreehouseDispatchers' thread. A daemon, so that a guest that is not ended cannot keep the test process. */
internal actual fun newZiplineThread(): CloseableCoroutineDispatcher =
  Executors.newSingleThreadExecutor {
    Thread(null, it, "zipline", ZIPLINE_THREAD_STACK_SIZE.toLong()).apply { isDaemon = true }
  }.asCoroutineDispatcher()
