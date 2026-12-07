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
@file:OptIn(InternalCallApi::class)

package dev.keliver.compose.ui.semantics

import dev.keliver.calls.compose.ui.semantics.RecordingSemanticsPropertyReceiver
import dev.keliver.calls.compose.ui.semantics.SemanticsPropertyReceiver
import dev.keliver.calls.runtime.InternalCallApi
import dev.keliver.compose.core.compose.ExtraSemanticsImpl
import dev.keliver.compose.ui.Modifier

/*
 * MS4-45 (docs/COMPOSE_GENERATOR_DESIGN.md §34): Compose's `Modifier.semantics {}` and `clearAndSetSemantics {}`,
 * written against the guest's recorded `SemanticsPropertyReceiver` (G3's mechanism, keliver-compose-calls). The
 * block runs here, once each time the modifier is written, recording each property it sets; the recording
 * crosses as JSON text on the modifier's wire element and the host replays it inside Compose's own `semantics {}`.
 * Like Compose's, these are plain functions (not composable), so every call site compiles unchanged. A state
 * the block reads is read where the modifier is written: the writer recomposes when it changes.
 */

private fun record(properties: SemanticsPropertyReceiver.() -> Unit): String {
  val scope = RecordingSemanticsPropertyReceiver()
  scope.properties()
  return scope.recorded.toString()
}

/** `Modifier.semantics`: the properties the block sets (`contentDescription = "…"`) are the node's semantics. */
public fun Modifier.semantics(
  mergeDescendants: Boolean = false,
  properties: SemanticsPropertyReceiver.() -> Unit,
): Modifier = then(ExtraSemanticsImpl(block = record(properties), mergeDescendants = mergeDescendants, clear = false))

/** `Modifier.clearAndSetSemantics`: drops the semantics of every descendant and sets the block's. */
public fun Modifier.clearAndSetSemantics(properties: SemanticsPropertyReceiver.() -> Unit): Modifier =
  then(ExtraSemanticsImpl(block = record(properties), mergeDescendants = false, clear = true))
