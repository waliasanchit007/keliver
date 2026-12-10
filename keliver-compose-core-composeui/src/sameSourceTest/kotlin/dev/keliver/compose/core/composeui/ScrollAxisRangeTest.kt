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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.core.composeui.scrollaxis.guest.ScrollAxisPanel as GuestScrollAxisPanel
import dev.keliver.compose.core.composeui.scrollaxis.native.ScrollAxisPanel as NativeScrollAxisPanel
import dev.keliver.compose.foundation.layout.Column as GuestColumn
import dev.keliver.compose.foundation.layout.height as guestHeight
import dev.keliver.compose.foundation.rememberScrollState as guestRememberScrollState
import dev.keliver.compose.foundation.verticalScroll as guestVerticalScroll
import dev.keliver.compose.material3.Text as GuestText
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.compose.ui.unit.dp as guestDp
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * MS4-45's remainder (docs/COMPOSE_GENERATOR_DESIGN.md §34): a guest's `horizontalScrollAxisRange` and
 * `verticalScrollAxisRange` reach the HOST's semantics node with the numbers native Compose gives the same source (the
 * semantics oracle compares them), follow the guest's state, and `ScrollBy` reaches the guest. A guest `verticalScroll`
 * is Compose's own on the host and needs no wire.
 */
@OptIn(ExperimentalTestApi::class)
class ScrollAxisRangeTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  private fun ComposeUiTest.settle(host: GuestOnHost) {
    repeat(8) {
      waitForIdle()
      host.pump()
    }
    waitForIdle()
  }

  private fun ComposeUiTest.describeContent(): String =
    SemanticsOracle.describe(onNodeWithTag(SemanticsOracle.CONTENT_TAG, useUnmergedTree = true).fetchSemanticsNode())

  /** Renders [native], describes it, then renders the guest in its place and returns both descriptions (the guest's host is kept open in [hosts]). */
  private fun ComposeUiTest.pair(native: @Composable () -> Unit, guest: @Composable () -> Unit): Triple<GuestOnHost, String, () -> String> {
    val host = guestOnHost { guest() }.also { hosts += it }
    var showGuest by mutableStateOf(false)
    setContent { MaterialTheme { Box(Modifier.fillMaxSize().testTag(SemanticsOracle.CONTENT_TAG)) { if (showGuest) host.root.Render(null) else native() } } }
    waitForIdle()
    val nativeTree = describeContent()
    showGuest = true
    settle(host)
    return Triple(host, nativeTree) { describeContent() }
  }

  @Test fun aGuestCustomScrollersRangesAreNativeComposesAndFollowItsState() = runComposeUiTest {
    val (host, nativeTree, guestTree) = pair({ NativeScrollAxisPanel() }, { GuestScrollAxisPanel() })
    assertTrue("verticalScrollAxisRange=40.0 of 200.0, reverse false" in nativeTree, nativeTree)
    assertTrue("horizontalScrollAxisRange=5.0 of 10.0, reverse true" in nativeTree, nativeTree)
    assertEquals("", SemanticsOracle.difference(nativeTree, guestTree()), "the guest's tree is native's")
    // The guest's state moves (a click inside the guest); the host's node follows, as native's does.
    onNodeWithText("more").performClick()
    settle(host)
    onNodeWithTag("custom", useUnmergedTree = true).fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].let {
      assertEquals(50f, it.value())
      assertEquals(200f, it.maxValue())
      assertEquals(false, it.reverseScrolling)
    }
    onNodeWithTag("custom", useUnmergedTree = true).fetchSemanticsNode().config[SemanticsProperties.HorizontalScrollAxisRange].let {
      assertEquals(5f, it.value())
      assertEquals(true, it.reverseScrolling)
    }
  }

  @Test fun scrollByOnTheHostsNodeReachesTheGuestAndTheRangeFollows() = runComposeUiTest {
    val (host, _, guestTree) = pair({ NativeScrollAxisPanel() }, { GuestScrollAxisPanel() })
    onNodeWithTag("custom", useUnmergedTree = true).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 25f) }
    settle(host)
    onNode(hasText("offset 65")).assertExists()
    assertTrue("verticalScrollAxisRange=65.0 of 200.0" in guestTree(), guestTree())
  }

  @Test fun aGuestVerticalScrollHasTheHostsOwnRange() = runComposeUiTest {
    val (_, nativeTree, guestTree) = pair(
      {
        val state = rememberScrollState()
        Column(Modifier.height(80.dp).verticalScroll(state)) { repeat(8) { androidx.compose.material3.Text("row $it", Modifier.height(30.dp)) } }
      },
      {
        val state = guestRememberScrollState()
        GuestColumn(GuestModifier.guestHeight(80.guestDp).guestVerticalScroll(state)) { repeat(8) { GuestText("row $it", GuestModifier.guestHeight(30.guestDp)) } }
      },
    )
    assertTrue("verticalScrollAxisRange=0.0 of " in nativeTree, nativeTree)
    assertEquals("", SemanticsOracle.difference(nativeTree, guestTree()), "a guest's own verticalScroll needs nothing from this row")
  }
}
