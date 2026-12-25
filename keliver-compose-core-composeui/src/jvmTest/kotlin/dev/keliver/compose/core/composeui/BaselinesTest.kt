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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import dev.keliver.calls.runtime.CallRecord
import dev.keliver.calls.runtime.InternalCallApi
import dev.keliver.compose.core.composeui.baselines.guest.AlignPanel as GuestAlignPanel
import dev.keliver.compose.core.composeui.baselines.guest.FlowPanel as GuestFlowPanel
import dev.keliver.compose.core.composeui.baselines.guest.PaddingPanel as GuestPaddingPanel
import dev.keliver.compose.core.composeui.baselines.native.AlignPanel as NativeAlignPanel
import dev.keliver.compose.core.composeui.baselines.native.FlowPanel as NativeFlowPanel
import dev.keliver.compose.core.composeui.baselines.native.PaddingPanel as NativePaddingPanel
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.paddingFrom
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Text on one baseline, and distances from it (docs/COMPOSE_GENERATOR_DESIGN.md §52): `alignByBaseline`, `alignBy`,
 * `paddingFromBaseline` and `paddingFrom`. The host's own Compose lays out, so the pixels equal native Compose's at density 1 and 2,
 * left to right and right to left. `baselines/guest/BaselinePanel.kt` differs from `baselines/native/BaselinePanel.kt` in its imports only.
 */
@OptIn(ExperimentalTestApi::class)
class BaselinesTest {
  private fun picture(density: Float, direction: LayoutDirection, native: @Composable () -> Unit, guest: (@Composable () -> Unit)?): ImageBitmap {
    var image: ImageBitmap? = null
    runSkikoComposeUiTest(size = Size(260f * density, 420f * density), density = Density(density)) {
      val host = guest?.let { content -> guestOnHost(density = density.toDouble()) { content() } }
      try {
        setContent {
          CompositionLocalProvider(LocalLayoutDirection provides direction) {
            MaterialTheme(colorScheme = lightColorScheme()) {
              Box(Modifier.fillMaxSize()) { if (host != null) host.root.Render(null) else native() }
            }
          }
        }
        repeat(8) {
          waitForIdle()
          host?.pump()
        }
        waitForIdle()
        image = captureToImage()
      } finally {
        host?.close()
      }
    }
    return image!!
  }

  /** The guest's picture equals the native one, in each density and direction; the native pictures are returned. */
  private fun assertSame(name: String, native: @Composable () -> Unit, guest: @Composable () -> Unit): List<ImageBitmap> =
    listOf(1f, 2f).flatMap { density ->
      LayoutDirection.entries.map { direction ->
        val file = "baselines/$name-${density.toInt()}x-$direction"
        val expected = picture(density, direction, native, null)
        val actual = picture(density, direction, native, guest)
        saveImage("$file-native.png", expected)
        saveImage("$file-guest.png", actual)
        assertEquals(0, differingPixels(expected, actual, "$file-diff.png"), "pixels that differ between native Compose and the guest: $file")
        expected
      }
    }

  @Test fun textsInARowShareTheirBaseline() {
    val aligned = assertSame("align", { NativeAlignPanel(true) }, { GuestAlignPanel(true) })
    val plain = picture(1f, LayoutDirection.Ltr, { NativeAlignPanel(false) }, null)
    // The modifiers move the native picture: a guest that dropped them could not pass.
    assertTrue(differingPixels(aligned.first(), plain, "baselines/align-moves.png") > 0)
  }

  @Test fun textsInAFlowRowShareTheirLinesBaseline() {
    val aligned = assertSame("flow", { NativeFlowPanel(true) }, { GuestFlowPanel(true) })
    val plain = picture(1f, LayoutDirection.Ltr, { NativeFlowPanel(false) }, null)
    assertTrue(differingPixels(aligned.first(), plain, "baselines/flow-moves.png") > 0)
  }

  @Test fun distancesFromABaselineAreTheSame() {
    assertSame("padding", { NativePaddingPanel() }, { GuestPaddingPanel() })
  }

  /** A line this host does not know (a newer guest's) leaves the modifier off, is reported once, and the screen draws. */
  @OptIn(InternalCallApi::class)
  @Test
  fun anUnknownLineLeavesTheModifierOff() {
    val unknown = dev.keliver.calls.compose.ui.layout.HorizontalAlignmentLine(CallRecord(99999))
    val reported = mutableListOf<String>()
    val before = GeneratedMismatches.sink
    GeneratedMismatches.reset()
    GeneratedMismatches.sink = { reported += it }
    try {
      val without = picture(1f, LayoutDirection.Ltr, {}) {
        Row {
          Text("one")
          Text("two")
        }
      }
      assertEquals(emptyList(), reported.toList())
      val with = picture(1f, LayoutDirection.Ltr, {}) {
        Row {
          Text("one", GuestModifier.alignBy(unknown))
          Text("two", GuestModifier.paddingFrom(unknown, before = 40.dp))
        }
      }
      assertEquals(0, differingPixels(without, with, "baselines/unknown-diff.png"))
      assertEquals(1, reported.size, reported.joinToString())
      assertTrue("99999" in reported.single(), reported.single())
    } finally {
      GeneratedMismatches.sink = before
      GeneratedMismatches.reset()
    }
  }
}
