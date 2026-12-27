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
@file:OptIn(dev.keliver.compose.wire.KeliverGeneratedApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.layout.Box as NativeBox
import androidx.compose.foundation.layout.Column as NativeColumn
import androidx.compose.foundation.layout.height as nativeHeight
import androidx.compose.foundation.layout.size as nativeSize
import androidx.compose.foundation.layout.width as nativeWidth
import androidx.compose.foundation.rememberScrollState as nativeScrollState
import androidx.compose.foundation.verticalScroll as nativeVerticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text as NativeText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier as NativeModifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp as NativeDp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp as nativeDp
import androidx.compose.ui.unit.sp as nativeSp
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.defaultMinSize
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.foundation.layout.heightIn
import dev.keliver.compose.foundation.layout.offset
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.layout.requiredHeight
import dev.keliver.compose.foundation.layout.requiredHeightIn
import dev.keliver.compose.foundation.layout.requiredSize
import dev.keliver.compose.foundation.layout.requiredSizeIn
import dev.keliver.compose.foundation.layout.requiredWidth
import dev.keliver.compose.foundation.layout.requiredWidthIn
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.foundation.layout.sizeIn
import dev.keliver.compose.foundation.layout.width
import dev.keliver.compose.foundation.layout.widthIn
import dev.keliver.compose.foundation.rememberScrollState
import dev.keliver.compose.foundation.verticalScroll
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.text.SpanStyle
import dev.keliver.compose.ui.text.TextStyle
import dev.keliver.compose.ui.text.buildAnnotatedString
import dev.keliver.compose.ui.text.withStyle
import dev.keliver.compose.ui.unit.Dp as GuestDp
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.ui.unit.em
import dev.keliver.compose.ui.unit.sp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertTrue

/** Lengths and text sizes no layout can hold: the host limits them, on every platform; Compose itself throws while it lays out. */
@OptIn(ExperimentalTestApi::class)
class HugeSizesTest {
  private val values = listOf(Float.NaN, -1e30f, -1e6f, -5f, 1e4f, 3e4f, 5e4f, 1e5f, 1e6f, 6e6f, 5e8f, 1e30f)

  private val places: List<Pair<String, @Composable (Float) -> Unit>> = listOf(
    "size" to { v -> Box(Modifier.size(v.dp)) { Text("a") } },
    "size of two" to { v -> Box(Modifier.size(v.dp, 20_000.dp)) { Text("a") } },
    "width" to { v -> Box(Modifier.width(v.dp)) { Text("a") } },
    "height" to { v -> Box(Modifier.height(v.dp)) { Text("a") } },
    "width then height" to { v -> Box(Modifier.width(v.dp).height(v.dp)) { Text("a") } },
    "required height then width" to { v -> Box(Modifier.requiredHeight(v.dp).requiredWidth(v.dp)) { Text("a") } },
    "a height in a required width" to { v -> Box(Modifier.requiredWidth(v.dp)) { Box(Modifier.height(v.dp)) { Text("a") } } },
    "requiredSize" to { v -> Box(Modifier.requiredSize(v.dp)) { Text("a") } },
    "requiredSize of two" to { v -> Box(Modifier.requiredSize(20_000.dp, v.dp)) { Text("a") } },
    "sizeIn, least" to { v -> Box(Modifier.sizeIn(minWidth = v.dp, minHeight = v.dp)) { Text("a") } },
    "sizeIn, most" to { v -> Box(Modifier.sizeIn(maxWidth = v.dp, maxHeight = v.dp)) { Text("a") } },
    "widthIn and heightIn" to { v -> Box(Modifier.widthIn(min = v.dp).heightIn(max = v.dp)) { Text("a") } },
    "requiredSizeIn" to { v -> Box(Modifier.requiredSizeIn(minWidth = v.dp, maxHeight = v.dp)) { Text("a") } },
    "requiredWidthIn and requiredHeightIn" to { v -> Box(Modifier.requiredWidthIn(min = v.dp).requiredHeightIn(min = v.dp)) { Text("a") } },
    "defaultMinSize" to { v -> Box(Modifier.defaultMinSize(v.dp, v.dp)) { Text("a") } },
    "padding" to { v -> Box(Modifier.padding(v.dp)) { Text("a") } },
    "offset" to { v -> Box(Modifier.offset(v.dp, v.dp)) { Text("a") } },
    "fontSize" to { v -> Text("font", fontSize = v.sp) },
    "fontSize in em" to { v -> Text("font", fontSize = v.em) },
    "lineHeight" to { v -> Text("line", lineHeight = v.sp) },
    "letterSpacing" to { v -> Text("letter", letterSpacing = v.sp) },
    "the fontSize of a style" to { v -> Text("font", style = TextStyle(fontSize = v.sp)) },
    "the fontSize of a span" to { v -> Text(buildAnnotatedString { withStyle(SpanStyle(fontSize = v.sp)) { append("font") } }) },
  )

  /** Each value in each place, in a scroll (where nothing else limits a height), measured and drawn at a phone's density. */
  @Test fun noLengthEndsTheHost() {
    val thrown = mutableListOf<String>()
    quietly {
      for ((name, content) in places) {
        for (value in values) {
          try {
            draw(3f) { content(value) }
          } catch (e: Throwable) {
            thrown += "$name($value): ${e::class.simpleName}: ${e.message?.take(110)}"
          }
        }
      }
      // The largest size there is, on the densest screen.
      for (name in listOf("size", "width", "height", "requiredSize", "padding")) {
        try {
          draw(5f) { places.first { it.first == name }.second(1e6f) }
        } catch (e: Throwable) {
          thrown += "$name at density 5: ${e.message?.take(110)}"
        }
      }
    }
    assertTrue(thrown.isEmpty(), "${thrown.size} throw:\n" + thrown.joinToString("\n"))
  }

  /** What is limited is said, once. */
  @Test fun aLimitedValueIsReportedOnce() {
    val said = mutableListOf<String>()
    quietly(said::add) {
      draw(3f) {
        for (v in listOf(6e6f, 7e6f)) {
          Box(Modifier.padding(v.dp))
          Text("a", fontSize = v.sp)
          Box(Modifier.requiredSize((v / 200).dp))
        }
      }
    }
    assertEquals(3, said.size, said.joinToString("\n"))
  }

  /** Compose draws these: the limits leave them as they are, `Infinity` and `Unspecified` included. */
  @Test fun whatComposeCanHoldIsNotLimited() {
    val said = mutableListOf<String>()
    quietly(said::add) {
      val sizes = listOf(
        40f to 60f,
        2_000f to 2_000f,
        100f to 20_000f,
        20_000f to 100f,
        Float.NaN to 30_000f,
        2_000f to Float.POSITIVE_INFINITY,
        Float.POSITIVE_INFINITY to Float.NaN,
      )
      for ((w, h) in sizes) {
        assertEquals(sizeOf { nativeSize(w.nativeDp, h.nativeDp) }, sizeOf { limitedSize(w.nativeDp, h.nativeDp) }, "size($w, $h)")
        assertEquals(sizeOf { nativeWidth(w.nativeDp).nativeHeight(h.nativeDp) }, sizeOf { limitedWidth(w.nativeDp).limitedHeight(h.nativeDp) }, "$w then $h")
      }
      for (v in listOf(Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, -20f, 50_000f)) assertEquals(NativeDp(v), GuestDp(v).toCompose())
      assertTrue(GuestDp(Float.NaN).toCompose().value.isNaN())
      assertEquals(1_000.nativeSp, 1_000.sp.toCompose())
    }
    assertEquals(emptyList(), said)
  }

  /** The reason for the limits: Compose throws on the same values, on every platform. If this fails, look whether they are still needed. */
  @Test fun composeItselfThrows() {
    val ofText = assertFails { drawNative { NativeText("font", fontSize = 1e30f.nativeSp) } }
    assertTrue("is out of range" in ofText.message.orEmpty(), ofText.toString())
    val ofSize = assertFails { drawNative { NativeBox(NativeModifier.nativeSize(50_000.nativeDp)) } }
    assertTrue("Can't represent" in ofSize.message.orEmpty(), ofSize.toString())
  }

  private fun sizeOf(modifier: NativeModifier.() -> NativeModifier): IntSize {
    var size = IntSize.Zero
    drawNative { NativeBox(NativeModifier.onSizeChanged { size = it }.modifier()) { NativeText("a") } }
    assertTrue(size != IntSize.Zero, "nothing was laid out")
    return size
  }

  private fun drawNative(content: @Composable () -> Unit) = runComposeUiTest {
    setContent {
      CompositionLocalProvider(LocalDensity provides Density(3f)) {
        MaterialTheme { NativeColumn(NativeModifier.nativeVerticalScroll(nativeScrollState())) { content() } }
      }
    }
    waitForIdle()
  }

  private fun draw(density: Float, content: @Composable () -> Unit) = runComposeUiTest {
    val host = guestOnHost { Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp)) { content() } }
    try {
      setContent { CompositionLocalProvider(LocalDensity provides Density(density)) { MaterialTheme { host.root.Render(null) } } }
      waitForIdle()
      host.pump()
      onRoot().captureToImage()
    } finally {
      host.close()
    }
  }

  private fun quietly(sink: (String) -> Unit = {}, block: () -> Unit) {
    val before = GeneratedMismatches.sink
    GeneratedMismatches.sink = sink
    GeneratedMismatches.reset()
    dev.keliver.compose.wire.WireMismatches.reset()
    connectWireMismatches()
    try {
      block()
    } finally {
      GeneratedMismatches.sink = before
      GeneratedMismatches.reset()
      dev.keliver.compose.wire.WireMismatches.reset()
    }
  }
}
