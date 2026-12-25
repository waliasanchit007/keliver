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
package dev.keliver.lifecycle.compose

import dev.keliver.compose.KeliverErrorStub
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

private const val COLLECT: String =
  "Keliver: a guest has no Android lifecycle to stop collecting with. Use collectAsState(): it collects while the composable that calls it is composed."

/** `androidx.lifecycle.compose.collectAsStateWithLifecycle`: named, so a screen gets the reason and not "unresolved reference". */
@Deprecated(COLLECT, level = DeprecationLevel.ERROR, replaceWith = ReplaceWith("collectAsState()", "androidx.compose.runtime.collectAsState"))
@KeliverErrorStub
@Suppress("UNUSED_PARAMETER", "UnusedReceiverParameter")
public fun StateFlow<*>.collectAsStateWithLifecycle(vararg lifecycle: Any?): Nothing = throw UnsupportedOperationException()

@Deprecated(COLLECT, level = DeprecationLevel.ERROR)
@KeliverErrorStub
@Suppress("UNUSED_PARAMETER", "UnusedReceiverParameter")
public fun Flow<*>.collectAsStateWithLifecycle(initialValue: Any?, vararg lifecycle: Any?): Nothing = throw UnsupportedOperationException()
