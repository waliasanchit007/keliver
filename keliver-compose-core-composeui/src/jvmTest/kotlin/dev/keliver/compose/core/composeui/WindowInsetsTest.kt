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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.core.composeui.windowinsets.guest.InsetsPanel as GuestInsetsPanel
import dev.keliver.compose.core.composeui.windowinsets.guest.InsetsScaffold as GuestInsetsScaffold
import dev.keliver.compose.core.composeui.windowinsets.guest.InsetsSheet as GuestInsetsSheet
import dev.keliver.compose.core.composeui.windowinsets.guest.InsetsValues as GuestInsetsValues
import dev.keliver.compose.core.composeui.windowinsets.native.InsetsPanel as NativeInsetsPanel
import dev.keliver.compose.core.composeui.windowinsets.native.InsetsScaffold as NativeInsetsScaffold
import dev.keliver.compose.core.composeui.windowinsets.native.InsetsSheet as NativeInsetsSheet
import dev.keliver.compose.core.composeui.windowinsets.native.InsetsValues as NativeInsetsValues
import dev.keliver.compose.foundation.layout.WindowInsetsCodec
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json

/**
 * Window insets as in Compose (docs/COMPOSE_GENERATOR_DESIGN.md §46). A guest DESCRIBES an inset and the host's own Compose resolves it,
 * so the consumption under a Scaffold and the keyboard's animation are Compose's. `windowinsets/guest/InsetsPanel.kt` differs from
 * `windowinsets/native/InsetsPanel.kt` in its imports only; the harness injects the insets (a status bar, a navigation bar, a display
 * cutout on each side and a keyboard) as a host does, and the pixels equal Compose's. The keyboard moves through three heights with no
 * message from the host to the guest and none back: the wire does not grow.
 */
@OptIn(ExperimentalTestApi::class)
class WindowInsetsTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  private fun ComposeUiTest.settle(host: GuestOnHost?) {
    repeat(PUMPS) {
      waitForIdle()
      host?.pump()
    }
    waitForIdle()
  }

  @Composable
  private fun Theme(ime: Int, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = lightColorScheme()) {
      WithInjectedInsets(InjectedInsets(top = 24, bottom = 30, left = 10, right = 12, ime = ime), content)
    }
  }

  private companion object {
    const val PUMPS = 8
    val HEIGHTS = listOf(0, 40, 80)
  }

  /** One picture per keyboard height, on one side: native Compose when [guest] is null. */
  private fun ComposeUiTest.pictures(guest: GuestOnHost?, native: @Composable () -> Unit): List<ImageBitmap> {
    val ime = mutableStateOf(HEIGHTS.first())
    setContent {
      Theme(ime.value) {
        Box(Modifier.size(180.dp, 300.dp).testTag("slot")) {
          if (guest != null) guest.root.Render(null) else native()
        }
      }
    }
    settle(guest)
    return HEIGHTS.map { height ->
      ime.value = height
      settle(guest)
      onNodeWithTag("slot").captureToImage()
    }
  }

  @Test fun theInsetsDrawTheSamePixelsNativelyAndAsAGuestAndTheKeyboardCostsNoMessage() {
    var native: List<ImageBitmap> = emptyList()
    runComposeUiTest { native = pictures(null) { NativeInsetsPanel() } }
    var guest: List<ImageBitmap> = emptyList()
    var wireBefore = 0
    var wireAfter = 0
    runComposeUiTest {
      val host = guestOnHost { GuestInsetsPanel() }
      hosts += host
      val ime = mutableStateOf(HEIGHTS.first())
      setContent {
        Theme(ime.value) { Box(Modifier.size(180.dp, 300.dp).testTag("slot")) { host.root.Render(null) } }
      }
      settle(host)
      wireBefore = host.wire.size
      guest = HEIGHTS.map { height ->
        ime.value = height
        settle(host)
        onNodeWithTag("slot").captureToImage()
      }
      wireAfter = host.wire.size
    }
    HEIGHTS.indices.forEach { i ->
      saveImage("window-insets/panel-native-${HEIGHTS[i]}.png", native[i])
      saveImage("window-insets/panel-guest-${HEIGHTS[i]}.png", guest[i])
      assertEquals(
        0,
        differingPixels(native[i], guest[i], "window-insets/panel-diff-${HEIGHTS[i]}.png"),
        "pixels that differ between native Compose and the guest, keyboard at ${HEIGHTS[i]} px",
      )
    }
    // The keyboard really moved the picture (an injection that changed nothing would pass the check above).
    assertTrue(differingPixels(native[0], native[2], "window-insets/ime-moves.png") > 0, "the keyboard's inset changes the native picture")
    assertEquals(wireBefore, wireAfter, "the keyboard's animation sends no message between the host and the guest")
  }

  /** A name this host does not know (a newer guest's) is zero insets and is reported; the screen still draws. */
  @OptIn(RedwoodCodegenApi::class, KeliverGeneratedApi::class)
  @Test
  fun anUnknownInsetNameIsZeroAndNeverThrown() = runComposeUiTest {
    val reported = mutableListOf<String>()
    val before = GeneratedMismatches.sink
    GeneratedMismatches.reset()
    GeneratedMismatches.sink = { reported += it }
    try {
      val unknown = WindowInsetsCodec.fromJson(Json.parseToJsonElement("""{"union":["futureInset",[0,3,0,0]]}"""))
      var top = -1
      var left = -1
      setContent {
        Theme(0) {
          val resolved = unknown.toCompose()
          top = resolved.getTop(LocalDensity.current)
          left = resolved.getLeft(LocalDensity.current, LocalLayoutDirection.current)
        }
      }
      waitForIdle()
      assertEquals(3, top)
      assertEquals(0, left)
      assertEquals(1, reported.size, reported.joinToString())
    } finally {
      GeneratedMismatches.sink = before
      GeneratedMismatches.reset()
    }
  }

  /** `only(Start)` and `only(End)` follow the layout direction, as Compose's sides do. */
  @OptIn(RedwoodCodegenApi::class, KeliverGeneratedApi::class)
  @Test
  fun startAndEndFollowTheLayoutDirection() = runComposeUiTest {
    // Fixed(left = 5, top = 0, right = 9, bottom = 0), then only(Start) (bits 9) and only(End) (bits 6).
    val start = WindowInsetsCodec.fromJson(Json.parseToJsonElement("""{"only":[[5,0,9,0],9]}"""))
    val end = WindowInsetsCodec.fromJson(Json.parseToJsonElement("""{"only":[[5,0,9,0],6]}"""))
    val seen = mutableListOf<List<Int>>()
    setContent {
      listOf(LayoutDirection.Ltr, LayoutDirection.Rtl).forEach { direction ->
        CompositionLocalProvider(LocalLayoutDirection provides direction) {
          val density = LocalDensity.current
          val s = start.toCompose()
          val e = end.toCompose()
          seen += listOf(s.getLeft(density, direction), s.getRight(density, direction), e.getLeft(density, direction), e.getRight(density, direction))
        }
      }
    }
    waitForIdle()
    assertEquals(listOf(listOf(5, 0, 0, 9), listOf(0, 9, 5, 0)), seen.take(2))
  }

  /** A sheet's scene (its popup layer included) at a keyboard of 50 px, on one side. */
  private fun sheetPicture(zero: Boolean, guest: Boolean): ImageBitmap {
    var image: ImageBitmap? = null
    runSkikoComposeUiTest(size = Size(360f, 640f), density = Density(1f)) {
      mainClock.autoAdvance = false
      val host = if (guest) guestOnHost { GuestInsetsSheet(zero) }.also { hosts += it } else null
      setContent {
        Theme(50) { Box(Modifier.size(360.dp, 640.dp)) { if (host != null) host.root.Render(null) else NativeInsetsSheet(zero) } }
      }
      repeat(40) {
        mainClock.advanceTimeByFrame()
        host?.pump(mainClock.currentTime * 1_000_000)
      }
      image = captureToImage()
    }
    return image!!
  }

  @Test fun aSheetsContentWindowInsetsAreTheInsetsTheGuestDescribed() {
    val natives = listOf(true, false).map { zero ->
      val native = sheetPicture(zero, guest = false)
      val guest = sheetPicture(zero, guest = true)
      saveImage("window-insets/sheet-$zero-native.png", native)
      saveImage("window-insets/sheet-$zero-guest.png", guest)
      assertEquals(0, differingPixels(native, guest, "window-insets/sheet-$zero-diff.png"), "pixels that differ between native Compose and the guest (zero insets: $zero)")
      native
    }
    assertTrue(differingPixels(natives[0], natives[1], "window-insets/sheet-insets-move.png") > 0, "the sheet's content insets change the native picture")
  }

  @Test fun theDefaultsInsetsAndAsPaddingValuesDrawTheSamePixelsAtEachKeyboardHeight() {
    var native: List<ImageBitmap> = emptyList()
    runComposeUiTest { native = pictures(null) { NativeInsetsValues() } }
    var guest: List<ImageBitmap> = emptyList()
    runComposeUiTest {
      val host = guestOnHost { GuestInsetsValues() }
      hosts += host
      guest = pictures(host) { }
    }
    HEIGHTS.indices.forEach { i ->
      saveImage("window-insets/values-${HEIGHTS[i]}-native.png", native[i])
      saveImage("window-insets/values-${HEIGHTS[i]}-guest.png", guest[i])
      assertEquals(
        0,
        differingPixels(native[i], guest[i], "window-insets/values-${HEIGHTS[i]}-diff.png"),
        "pixels that differ between native Compose and the guest, keyboard at ${HEIGHTS[i]} px",
      )
    }
    assertTrue(differingPixels(native[0], native[2], "window-insets/values-ime-moves.png") > 0, "the keyboard moves the native picture")
  }

  /** A Scaffold pads and does not consume: the content consumes, at each keyboard height, as in Compose. */
  @Test fun aScaffoldPadsItsContentAndTheContentConsumesAsInCompose() {
    listOf(true, false).forEach { contentInsets ->
      var native: List<ImageBitmap> = emptyList()
      runComposeUiTest { native = pictures(null) { NativeInsetsScaffold(contentInsets) } }
      var guest: List<ImageBitmap> = emptyList()
      runComposeUiTest {
        val host = guestOnHost { GuestInsetsScaffold(contentInsets) }
        hosts += host
        guest = pictures(host) { }
      }
      HEIGHTS.indices.forEach { i ->
        saveImage("window-insets/scaffold-$contentInsets-${HEIGHTS[i]}-native.png", native[i])
        saveImage("window-insets/scaffold-$contentInsets-${HEIGHTS[i]}-guest.png", guest[i])
        assertEquals(
          0,
          differingPixels(native[i], guest[i], "window-insets/scaffold-$contentInsets-${HEIGHTS[i]}-diff.png"),
          "pixels that differ between native Compose and the guest (contentWindowInsets zero: $contentInsets, keyboard ${HEIGHTS[i]} px)",
        )
      }
    }
  }
}
