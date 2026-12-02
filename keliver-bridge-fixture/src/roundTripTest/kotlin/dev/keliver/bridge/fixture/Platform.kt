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
package dev.keliver.bridge.fixture

import kotlinx.coroutines.CloseableCoroutineDispatcher
import okio.Path

/** The fixture guest's development build (its Zipline modules and manifest), named by the test task. */
internal expect fun fixtureGuestDir(): Path

/** Identifies the calling thread: equal for two calls on the same thread. */
internal expect fun currentThreadId(): Any

/** A single thread for Zipline, with a stack QuickJS can run in (8 MiB on iOS, as the hosts give it). */
internal expect fun ziplineDispatcher(): CloseableCoroutineDispatcher
