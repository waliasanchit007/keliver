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
import kotlinx.cinterop.toKString
import kotlinx.coroutines.CloseableCoroutineDispatcher
import okio.Path
import okio.Path.Companion.toPath
import platform.posix.getenv

/** The simulator reads the host's file system; the test task names the directory (build.gradle). */
@OptIn(ExperimentalForeignApi::class)
internal actual fun fixtureGuestDir(): Path =
  checkNotNull(getenv("KELIVER_FIXTURE_GUEST_DIR")?.toKString()) { "run through Gradle's iosSimulatorArm64Test" }.toPath()

internal actual fun newZiplineThread(): CloseableCoroutineDispatcher =
  SingleThreadDispatcher(name = "zipline", stackSize = ZIPLINE_THREAD_STACK_SIZE)
