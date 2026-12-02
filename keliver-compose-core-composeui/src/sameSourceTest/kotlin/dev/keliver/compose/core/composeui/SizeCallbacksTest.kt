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
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.core.composeui.samples.guest.PlacedReadout as GuestPlacedReadout
import dev.keliver.compose.core.composeui.samples.guest.PositionReadout as GuestPositionReadout
import dev.keliver.compose.core.composeui.samples.guest.SizeReadout as GuestSizeReadout
import dev.keliver.compose.core.composeui.samples.guest.VisibilityReadout as GuestVisibilityReadout
import dev.keliver.compose.core.composeui.samples.native.PlacedReadout as NativePlacedReadout
import dev.keliver.compose.core.composeui.samples.native.PositionReadout as NativePositionReadout
import dev.keliver.compose.core.composeui.samples.native.SizeReadout as NativeSizeReadout
import dev.keliver.compose.core.composeui.samples.native.VisibilityReadout as NativeVisibilityReadout
import dev.keliver.compose.foundation.layout.fillMaxWidth as guestFillMaxWidth
import dev.keliver.compose.foundation.layout.height as guestHeight
import dev.keliver.compose.material3.Text as GuestText
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.compose.ui.layout.onSizeChanged as guestOnSizeChanged
import dev.keliver.compose.ui.unit.IntSize as GuestIntSize
import dev.keliver.compose.ui.unit.dp as guestDp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * MS4-46: size and position callbacks (`onSizeChanged`, `onGloballyPositioned`, `onPlaced`, `onVisibilityChanged`).
 * The real Compose modifier runs on the host and its value crosses to the guest as an event (payload words, then
 * the handle), through the real protocol as JSON. Each sample is compiled once against Compose and once against the
 * generated guest API, and draws the same pixels; and a resize reaches the guest once per layout change.
 */
@OptIn(ExperimentalTestApi::class)
class SizeCallbacksTest {
  private fun ComposeUiTest.samePixels(name: String, native: @Composable () -> Unit, guest: @Composable () -> Unit, tap: EventTap? = null): GuestOnHost {
    val host = guestOnHost(tap) { guest() }
    var showGuest by mutableStateOf(false)
    setContent {
      Theme {
        Box(Modifier.size(360.dp, 400.dp).testTag("slot")) {
          if (showGuest) Box(Modifier.testTag("guest")) { host.root.Render(null) } else native()
        }
      }
    }
    waitForIdle()
    val nativeImage = onNodeWithTag("slot").captureToImage()
    showGuest = true
    // The host lays out, reports the value, and the guest composes again with it.
    repeat(4) {
      waitForIdle()
      host.pump()
    }
    waitForIdle()
    val guestImage = onNodeWithTag("slot").captureToImage()
    saveImage("ms4-46/$name-native.png", nativeImage)
    saveImage("ms4-46/$name-guest.png", guestImage)
    writeArtifact("ms4-46/$name-wire.json", host.wire.joinToString("\n").encodeToByteArray())
    assertEquals(0, differingPixels(nativeImage, guestImage, "ms4-46/$name-diff.png"), "$name: pixels that differ between native Compose and the generated guest")
    return host
  }

  @Test fun onSizeChangedDrawsTheSameAsNative() = runComposeUiTest {
    val tap = EventTap()
    val host = samePixels("size", native = { NativeSizeReadout() }, guest = { GuestSizeReadout() }, tap = tap)
    val (w, h) = with(density) { 328.dp.roundToPx() to 48.dp.roundToPx() }
    onNode(hasText("Measured $w x $h px")).assertExists()
    // One report: two words (the width and the height) and the handle.
    assertEquals(3, tap.sent.size, "one size report: ${tap.sent}")
    waitForIdle()
    assertNull(host.takeBatch(), "steady once the size was applied")
    host.close()
  }

  @Test fun onGloballyPositionedSendsASnapshotThatDrawsTheSameAsNative() = runComposeUiTest {
    val tap = EventTap()
    val host = samePixels("positioned", native = { NativePositionReadout() }, guest = { GuestPositionReadout() }, tap = tap)
    // 20 words (size, three positions, three bounds) and the handle, once: the guest's recomposition (the new
    // text) gave the host a new lambda, and Compose called it again with the same coordinates, which were not resent.
    assertEquals(21, tap.sent.size, "one snapshot: ${tap.sent.size} events")
    val (w, h, x) = with(density) { Triple(120.dp.roundToPx(), 40.dp.roundToPx(), 24.dp.roundToPx()) }
    onNode(hasText("size ${w}x$h, root $x,", substring = true)).assertExists()
    host.close()
  }

  @Test fun onPlacedDrawsTheSameAsNative() = runComposeUiTest {
    val host = samePixels("placed", native = { NativePlacedReadout() }, guest = { GuestPlacedReadout() })
    val (x, y) = with(density) { 20.dp.roundToPx() to 64.dp.roundToPx() }
    onNode(hasText("placed at $x,$y in parent")).assertExists()
    host.close()
  }

  @Test fun onVisibilityChangedDrawsTheSameAsNative() = runComposeUiTest {
    val host = samePixels("visibility", native = { NativeVisibilityReadout() }, guest = { GuestVisibilityReadout() })
    onNode(hasText("Visible")).assertExists()
    host.close()
  }

  /**
   * The gate: a resize reaches the guest once per layout change. The host's container takes three widths; the
   * guest's box fills it, and its `onSizeChanged` lambda is called once for the first layout and once for each
   * new width. The guest recomposing (its text changes on every report, so the host's renderer recomposes and
   * hands Compose a new lambda, which Compose calls again) sends nothing more.
   */
  @Test fun aResizeReachesTheGuestOncePerLayoutChange() = runComposeUiTest {
    val tap = EventTap()
    val reports = mutableStateListOf<GuestIntSize>()
    val host = guestOnHost(tap) {
      dev.keliver.compose.foundation.layout.Column {
        dev.keliver.compose.foundation.layout.Box(GuestModifier.guestFillMaxWidth().guestHeight(40.guestDp).guestOnSizeChanged { reports += it })
        GuestText("reports: ${reports.size}")
      }
    }
    var width by mutableStateOf(200)
    setContent { Theme { Box(Modifier.width(width.dp)) { host.root.Render(null) } } }
    fun settle() {
      repeat(3) {
        waitForIdle()
        host.pump()
      }
      waitForIdle()
    }
    fun size(widthDp: Int) = with(density) { GuestIntSize(widthDp.dp.roundToPx(), 40.dp.roundToPx()) }
    settle()
    assertEquals(listOf(size(200)), reports.toList(), "the first layout")
    for (w in listOf(240, 300, 300, 180)) {
      width = w
      settle()
    }
    assertEquals(
      listOf(size(200), size(240), size(300), size(180)),
      reports.toList(),
      "once per layout change: the repeated width 300 is not a change",
    )
    assertEquals(4 * 3, tap.sent.size, "three events per report (two words and the handle), and nothing else")
    onNode(hasText("reports: 4")).assertExists()
    assertTrue(tap.sent.all { it.tag.value == 1000 }, "every report travels on the modifier-event channel")
    host.close()
  }

  @Composable
  private fun Theme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF6750A4), secondaryContainer = Color(0xFFE8DEF8)), content = content)
  }
}
