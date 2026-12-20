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

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.keliver.compose.core.modifier.ExtraSemantics
import dev.keliver.compose.foundation.layout.Column as GuestColumn
import dev.keliver.compose.foundation.layout.padding as guestPadding
import dev.keliver.compose.material3.Text as GuestText
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.compose.ui.platform.testTag as guestTestTag
import dev.keliver.compose.ui.unit.dp as guestDp
import kotlin.math.roundToInt
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * MS4-30 slice 2: the editor's hook at [ScopedChildren]. A [WidgetDecorator] is given each widget's guest modifier (a
 * guest `testTag` arrives as `ExtraSemantics`) and its answer goes in front of the widget's own modifiers; with none
 * provided (every app's host) nothing is added.
 */
@OptIn(ExperimentalTestApi::class, KeliverWidgetDecoratorApi::class)
class WidgetDecoratorTest {
  private var host: GuestOnHost? = null

  @AfterTest fun close() {
    host?.close()
  }

  /** What the decorator found on each widget it was asked about: a handle, or `-`. */
  private val asked = mutableListOf<String>()

  /** The size the tagged widget's decoration was laid out at. */
  private var decoratedSize: IntSize? = null

  /** The editor's reading: the number after `keliver-editor:` in a semantics block the guest recorded. */
  private val decorator = WidgetDecorator { m ->
    var block: String? = null
    m.forEach { if (it is ExtraSemantics) block = it.block }
    val handle = block?.let { Regex("keliver-editor:(\\d+)").find(it)?.groupValues?.get(1) }
    asked += handle ?: "-"
    handle?.let { Modifier.onGloballyPositioned { c -> decoratedSize = c.size } }
  }

  private fun ComposeUiTest.start(withDecorator: Boolean) {
    val h = guestOnHost {
      GuestColumn {
        GuestText("same", GuestModifier.guestPadding(8.guestDp).guestTestTag("keliver-editor:7"))
        GuestText("same", GuestModifier.guestPadding(8.guestDp))
      }
    }
    host = h
    setContent {
      if (withDecorator) {
        CompositionLocalProvider(LocalWidgetDecorator provides decorator) { h.root.Render(null) }
      } else {
        h.root.Render(null)
      }
    }
    repeat(2) {
      Snapshot.sendApplyNotifications()
      h.pump()
      waitForIdle()
    }
  }

  @Test fun theDecorationGoesInFrontOfTheWidgetsOwnModifiers() = runComposeUiTest {
    start(withDecorator = true)
    val size = decoratedSize ?: error("the tagged widget was not decorated")
    // The untagged twin's text semantics sit inside its padding: the decoration, in front, is 8 dp larger on each side.
    val texts = onAllNodesWithText("same").fetchSemanticsNodes().map { it.boundsInRoot }
    assertEquals(2, texts.size)
    val untagged = texts.maxBy { it.top } // the second text, below the first
    val padding = with(density) { 16.dp.toPx() }
    assertEquals((untagged.width + padding).roundToInt(), size.width)
    assertEquals((untagged.height + padding).roundToInt(), size.height)
  }

  @Test fun everyWidgetIsAskedAndOneAnsweredNullForIsLeftAsItIs() = runComposeUiTest {
    start(withDecorator = true)
    // The column and both texts (each composition asks again: the distinct answers count).
    assertEquals(setOf("7", "-"), asked.toSet())
    assertTrue(asked.count { it == "-" } >= 2, "the column and the plain text: $asked")
  }

  @Test fun withNoDecoratorProvidedNothingIsAdded() = runComposeUiTest {
    start(withDecorator = false)
    assertTrue(asked.isEmpty())
    assertNull(decoratedSize)
    // The guest's own tag is still the node's semantics, as on a device.
    onAllNodesWithTag("keliver-editor:7").assertCountEquals(1)
  }
}
