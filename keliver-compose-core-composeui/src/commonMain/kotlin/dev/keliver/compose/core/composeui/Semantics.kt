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
package dev.keliver.compose.core.composeui

import androidx.compose.foundation.progressSemantics
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import dev.keliver.calls.composeui.replaySemanticsPropertyReceiver
import dev.keliver.compose.core.modifier.ExtraProgressSemantics
import dev.keliver.compose.core.modifier.ExtraSemantics

/**
 * MS4-45 (docs/COMPOSE_GENERATOR_DESIGN.md §34): the host's half of `Modifier.semantics {}` and
 * `clearAndSetSemantics {}`. The guest's recorded block is parsed once per change and replayed inside Compose's
 * own `semantics {}`, so the node's semantics are what Compose gives the same properties set natively.
 */
/** `Modifier.progressSemantics`: Compose's own modifier, called with the guest's values. */
@Composable
internal fun Modifier.applyExtraProgressSemantics(p: ExtraProgressSemantics, owner: GeneratedWidget?): Modifier =
  if (p.indeterminate) progressSemantics() else progressSemantics(p.value, p.rangeStart..p.rangeEnd, p.steps)

@Composable
internal fun Modifier.applyExtraSemantics(s: ExtraSemantics, owner: GeneratedWidget?): Modifier {
  ReportUnknownCommandsToTheHost()
  val commands = remember(s.block) { parseBlock(s.block) }
  return if (s.clear) {
    clearAndSetSemantics { commands?.let { replaySemanticsPropertyReceiver(it) } }
  } else {
    semantics(mergeDescendants = s.mergeDescendants) { commands?.let { replaySemanticsPropertyReceiver(it) } }
  }
}
