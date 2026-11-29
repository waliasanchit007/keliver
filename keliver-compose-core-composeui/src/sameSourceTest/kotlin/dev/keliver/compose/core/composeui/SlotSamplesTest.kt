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
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.core.composeui.samples.guest.ConstraintsPanel as GuestConstraintsPanel
import dev.keliver.compose.core.composeui.samples.guest.DecoratedField as GuestDecoratedField
import dev.keliver.compose.core.composeui.samples.guest.ListItems as GuestListItems
import dev.keliver.compose.core.composeui.samples.guest.ScaffoldScreen as GuestScaffoldScreen
import dev.keliver.compose.core.composeui.samples.native.ConstraintsPanel as NativeConstraintsPanel
import dev.keliver.compose.core.composeui.samples.native.DecoratedField as NativeDecoratedField
import dev.keliver.compose.core.composeui.samples.native.ListItems as NativeListItems
import dev.keliver.compose.core.composeui.samples.native.ScaffoldScreen as NativeScaffoldScreen
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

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
  ): GuestOnHost {
    val host = guestOnHost { guest() }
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
   * U3: `padding(innerPadding)` resolves on the host with no extra round trip. One frame of the guest is
   * all it takes: the pixels match after it, and the host has nothing to report that would start another.
   */
  @Test fun scaffoldWithTopBarAndFabInOneFrame() = runComposeUiTest {
    val host = samePixels("scaffold", pumps = 1, native = { NativeScaffoldScreen() }, guest = { GuestScaffoldScreen() })
    waitForIdle()
    assertNull(host.takeBatch(), "the guest needed no second frame after the host's first")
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

  @Test fun decoratedField() = runComposeUiTest {
    val host = samePixels("decorated-field", pumps = 3, native = { NativeDecoratedField() }, guest = { GuestDecoratedField() })
    assertNotNull(host)
  }

  @Composable
  private fun Theme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF6750A4), secondaryContainer = Color(0xFFE8DEF8)), content = content)
  }
}
