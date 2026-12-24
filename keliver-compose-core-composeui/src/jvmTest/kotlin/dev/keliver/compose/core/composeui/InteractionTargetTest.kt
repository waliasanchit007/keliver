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
@file:OptIn(dev.keliver.RedwoodCodegenApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.Modifier as KeliverModifier
import dev.keliver.compose.core.modifier.ExtraInteraction
import dev.keliver.compose.core.modifier.GenClickable1
import dev.keliver.compose.ui.semantics.Role
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Design §46b: `ExtraInteraction.target` 1 and 2 name a part of a widget, so a report with one is never the source of the
 * click that follows it: a host of this release ignores it.
 */
@OptIn(ExperimentalTestApi::class)
class InteractionTargetTest {
  private class Report(override val target: Int) : ExtraInteraction {
    override val onState = 7
    override val mask = 1
    override val ack = 0
  }

  private object Click : GenClickable1 {
    override val enabled = true
    override val onClickLabel = ""
    override val onClickLabelIsDefault = true
    override val role = Role.Button
    override val roleIsDefault = true
    override val onClick = 3
  }

  /** What the host sends the guest when a finger goes down on a click that [target]'s report precedes. */
  private fun sentOnPress(target: Int): List<Int> {
    val sent = mutableListOf<Int>()
    val owner = object : GeneratedWidget {
      override var modifierEventSink: ((Int) -> Unit)? = { sent += it }
    }
    val chain: KeliverModifier = Report(target).then(Click)
    var onPress = emptyList<Int>()
    runComposeUiTest {
      setContent { Box(Modifier.testTag("row").size(40.dp).applyGenerated(chain, owner)) }
      onNodeWithTag("row").performTouchInput { down(center) }
      waitForIdle()
      // Read before the screen goes: an element that leaves reports 0.
      onPress = sent.toList()
    }
    return onPress
  }

  @Test fun aReportForTheElementIsTheNextClicksSource() {
    // Pressed (bit 1), then the handle.
    assertEquals(listOf(-2, 7), sentOnPress(0))
  }

  @Test fun aReportForAPartOfAWidgetIsNotTheNextClicksSource() {
    for (target in 1..2) assertEquals(emptyList(), sentOnPress(target), "target $target")
  }
}
