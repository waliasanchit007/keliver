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

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.core.modifier.ExtraSemantics
import dev.keliver.widget.KeliverFrameWidgetApi
import dev.keliver.widget.compose.LocalFrameReplay
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * MS4-36 (8): a frame replayed from the store has no guest to answer a semantics action (and its labels may be placeholders), so
 * `applyExtraSemantics` offers none; live, the same modifier offers its `onClick`.
 */
@OptIn(ExperimentalTestApi::class, KeliverFrameWidgetApi::class)
class FrameReplaySemanticsActionsTest {
  private val clickable = object : ExtraSemantics {
    override val block: String get() = "[]"
    override val mergeDescendants: Boolean get() = false
    override val clear: Boolean get() = false
    override val actions: String get() = """[{"k":"onClick","l":"Open"}]"""
    override val onAction: Int get() = -1
    override val hasHorizontalRange: Boolean get() = false
    override val horizontalValue: Float get() = 0f
    override val horizontalMaxValue: Float get() = 0f
    override val horizontalReverse: Boolean get() = false
    override val hasVerticalRange: Boolean get() = false
    override val verticalValue: Float get() = 0f
    override val verticalMaxValue: Float get() = 0f
    override val verticalReverse: Boolean get() = false
  }

  private fun clickActionNodes(replay: Boolean): Int {
    var count = -1
    runComposeUiTest {
      setContent {
        CompositionLocalProvider(LocalFrameReplay provides replay) {
          Box(Modifier.size(20.dp).applyExtraSemantics(clickable, null))
        }
      }
      waitForIdle()
      count = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick), useUnmergedTree = true).fetchSemanticsNodes().size
    }
    return count
  }

  @Test fun aLiveNodeOffersItsClickAction() {
    assertEquals(1, clickActionNodes(replay = false))
  }

  @Test fun aReplayedNodeOffersNoAction() {
    assertEquals(0, clickActionNodes(replay = true))
  }
}
