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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.core.composeui.samples.guest.ConstraintsPanel as GuestConstraintsPanel
import dev.keliver.compose.core.composeui.samples.guest.DecoratedField as GuestDecoratedField
import dev.keliver.compose.core.composeui.samples.guest.ListItems as GuestListItems
import dev.keliver.compose.core.composeui.samples.guest.ScaffoldArithmetic as GuestScaffoldArithmetic
import dev.keliver.compose.core.composeui.samples.guest.ScaffoldList as GuestScaffoldList
import dev.keliver.compose.core.composeui.samples.guest.ScaffoldScreen as GuestScaffoldScreen
import dev.keliver.compose.core.composeui.samples.native.ConstraintsPanel as NativeConstraintsPanel
import dev.keliver.compose.core.composeui.samples.native.DecoratedField as NativeDecoratedField
import dev.keliver.compose.core.composeui.samples.native.ListItems as NativeListItems
import dev.keliver.compose.core.composeui.samples.native.ScaffoldArithmetic as NativeScaffoldArithmetic
import dev.keliver.compose.core.composeui.samples.native.ScaffoldList as NativeScaffoldList
import dev.keliver.compose.core.composeui.samples.native.ScaffoldScreen as NativeScaffoldScreen
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * MS4-09's same-source samples: slots that take a value (`Scaffold`, `BoxWithConstraints`), nullable
 * optional slots (`ListItem`) and a slot that places a composable (`BasicTextField`'s `decorationBox`),
 * each compiled once against Compose and once against the generated guest API, at 0 differing pixels.
 * The guest goes through the real protocol (as JSON) into the generated host renderers.
 */
@OptIn(ExperimentalTestApi::class)
class SlotSamplesTest {
  /** Draws [native], then the guest after [pumps] of its frames, and returns the guest on its host. */
  private fun ComposeUiTest.samePixels(
    name: String,
    pumps: Int,
    native: @Composable () -> Unit,
    guest: @Composable () -> Unit,
    tap: EventTap? = null,
  ): GuestOnHost {
    val host = guestOnHost(tap) { guest() }
    var showGuest by mutableStateOf(false)
    setContent {
      Theme {
        Box(Modifier.size(360.dp, 640.dp).testTag("slot")) {
          if (showGuest) {
            Box(Modifier.testTag("guest")) { host.root.Render(null) }
          } else {
            native()
          }
        }
      }
    }
    waitForIdle()
    val nativeImage = onNodeWithTag("slot").captureToImage()
    showGuest = true
    repeat(pumps) {
      waitForIdle()
      host.pump()
    }
    waitForIdle()
    val guestImage = onNodeWithTag("slot").captureToImage()
    saveImage("ms4-09/$name-native.png", nativeImage)
    saveImage("ms4-09/$name-guest.png", guestImage)
    writeArtifact("ms4-09/$name-wire.json", host.wire.joinToString("\n").encodeToByteArray())
    assertEquals(nativeImage.width to nativeImage.height, guestImage.width to guestImage.height, "sizes")
    assertEquals(0, differingPixels(nativeImage, guestImage, "ms4-09/$name-diff.png"), "$name: pixels that differ between native Compose and the generated guest")
    return host
  }

  /**
   * U3: `padding(innerPadding)` resolves on the host with no extra round trip. The guest's FIRST batch is
   * all the host ever gets: the picture is taken with no frame pumped after it (`pumps = 0`), the wire holds
   * that one batch, and the host sent the guest nothing (a reply batch would be applied before a later
   * capture, so the check is made at the first frame, not after it).
   */
  @Test fun scaffoldWithTopBarAndFabInOneFrame() = runComposeUiTest {
    val tap = EventTap()
    val host = samePixels(
      "scaffold",
      pumps = 0,
      native = { NativeScaffoldScreen(onOpen = {}) },
      guest = { GuestScaffoldScreen(onOpen = {}) },
      tap = tap,
    )
    assertEquals(1, host.wire.size, "the guest's first batch was the only one the host needed")
    assertEquals(emptyList(), tap.sent, "the host sent the guest nothing before its content: no round trip for padding(innerPadding)")
    waitForIdle()
    assertNull(host.takeBatch(), "and the guest needed no second frame after the host's first")
    assertEquals(emptyList(), tap.sent)
  }

  /** `contentPadding = innerPadding` on a lazy list: the same handle, resolved on the host, at 0 differing pixels. */
  @Test fun scaffoldWithALazyListTakingInnerPaddingAsContentPadding() = runComposeUiTest {
    samePixels("scaffold-list", pumps = 3, native = { NativeScaffoldList() }, guest = { GuestScaffoldList() })
    Unit
  }

  /**
   * M2: arithmetic on `innerPadding`. The guest's first read asks the host for its report; the host sends the
   * padding after layout (one event), the guest composes again with the real values, and the pixels then match
   * native Compose, where the values are known at once.
   */
  @Test fun arithmeticOnInnerPaddingWaitsForTheHostsReport() = runComposeUiTest {
    val tap = EventTap()
    val host = samePixels("scaffold-arithmetic", pumps = 4, native = { NativeScaffoldArithmetic() }, guest = { GuestScaffoldArithmetic() }, tap = tap)
    assertEquals(1, tap.sent.size, "one report, then steady: ${tap.sent}")
    waitForIdle()
    assertNull(host.takeBatch(), "nothing more crosses once the report was applied")
  }

  /** The values are predicted as zero until the report: the first frame has the right padding but the text reads 0. */
  @Test fun beforeTheReportTheGuestReadsZero() = runComposeUiTest {
    val tap = EventTap().also { it.hold = true }
    val host = guestOnHost(tap) { GuestScaffoldArithmetic() }
    setContent { Theme { Box(Modifier.size(360.dp, 640.dp)) { host.root.Render(null) } } }
    waitForIdle()
    onNode(hasText("Top padding: 0")).assertExists()
    host.close()
  }

  /** The measured constraints come back to the guest once (one round trip), and the content follows them. */
  @Test fun boxWithConstraints() = runComposeUiTest {
    val host = samePixels("constraints", pumps = 3, native = { NativeConstraintsPanel() }, guest = { GuestConstraintsPanel() })
    // Steady state: the constraints did not change, so nothing more crosses.
    waitForIdle()
    assertNull(host.takeBatch(), "no further changes once the constraints were reported")
  }

  @Test fun listItemWithAndWithoutItsOptionalSlots() = runComposeUiTest {
    samePixels("list-items", pumps = 3, native = { NativeListItems() }, guest = { GuestListItems() })
    Unit
  }

  /**
   * The decorated field draws the same as native, and typing into it (the real field, placed inside the guest's
   * decoration) sends `onValueChange` through the placeholder to the guest, whose state then redraws the field.
   */
  @Test fun decoratedField() = runComposeUiTest {
    val tap = EventTap()
    val host = samePixels("decorated-field", pumps = 3, native = { NativeDecoratedField() }, guest = { GuestDecoratedField() }, tap = tap)
    assertNotNull(host)
    assertEquals(emptyList(), tap.sent, "nothing is sent until the user types")
    val field = onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("guest")))
    field.assertTextContains("Hello")
    field.performTextInput("!")
    repeat(3) {
      waitForIdle()
      host.pump()
    }
    waitForIdle()
    assertTrue(tap.sent.isNotEmpty(), "the typed text crossed to the guest as an event")
    // The caret was at the start of the field, so the typed character went in front.
    field.assertTextContains("!Hello")
  }

  @Composable
  private fun Theme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF6750A4), secondaryContainer = Color(0xFFE8DEF8)), content = content)
  }
}
