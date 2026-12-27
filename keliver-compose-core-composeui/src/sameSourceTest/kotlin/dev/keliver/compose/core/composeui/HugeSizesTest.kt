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
import androidx.compose.foundation.layout.aspectRatio as nativeAspectRatio
import androidx.compose.foundation.layout.height as nativeHeight
import androidx.compose.foundation.layout.size as nativeSize
import androidx.compose.foundation.layout.width as nativeWidth
import androidx.compose.foundation.layout.windowInsetsPadding as nativeWindowInsetsPadding
import androidx.compose.foundation.rememberScrollState as nativeScrollState
import androidx.compose.foundation.verticalScroll as nativeVerticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text as NativeText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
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
import androidx.compose.ui.unit.em as nativeEm
import androidx.compose.ui.unit.sp as nativeSp
import dev.keliver.compose.animation.core.animateDpAsState
import dev.keliver.compose.animation.core.keyframes
import dev.keliver.compose.core.modifier.GenDefaultMinSize1
import dev.keliver.compose.core.modifier.GenHeightIn1
import dev.keliver.compose.core.modifier.GenOffset1
import dev.keliver.compose.core.modifier.GenPadding1
import dev.keliver.compose.core.modifier.GenPadding3
import dev.keliver.compose.core.modifier.GenRequiredHeight1
import dev.keliver.compose.core.modifier.GenSize1
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.IntrinsicSize
import dev.keliver.compose.foundation.layout.WindowInsets
import dev.keliver.compose.foundation.layout.add
import dev.keliver.compose.foundation.layout.asPaddingValues
import dev.keliver.compose.foundation.layout.aspectRatio
import dev.keliver.compose.foundation.layout.defaultMinSize
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.fillMaxWidth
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
import dev.keliver.compose.foundation.layout.windowInsetsBottomHeight
import dev.keliver.compose.foundation.layout.windowInsetsPadding
import dev.keliver.compose.foundation.layout.windowInsetsStartWidth
import dev.keliver.compose.foundation.layout.windowInsetsTopHeight
import dev.keliver.compose.foundation.rememberScrollState
import dev.keliver.compose.foundation.text.InlineTextContent
import dev.keliver.compose.foundation.text.appendInlineContent
import dev.keliver.compose.foundation.verticalScroll
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.text.Placeholder
import dev.keliver.compose.ui.text.PlaceholderVerticalAlign
import dev.keliver.compose.ui.text.SpanStyle
import dev.keliver.compose.ui.text.TextStyle
import dev.keliver.compose.ui.text.buildAnnotatedString
import dev.keliver.compose.ui.text.withStyle
import dev.keliver.compose.ui.unit.Dp as GuestDp
import dev.keliver.compose.ui.unit.TextUnit
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.ui.unit.em
import dev.keliver.compose.ui.unit.sp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertTrue
import kotlinx.serialization.SerializationException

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
    "padding, top only, of an empty box" to { v -> Box(Modifier.padding(top = v.dp)) },
    "aspectRatio" to { v -> Box(Modifier.fillMaxWidth().aspectRatio(v)) },
    "a tall aspectRatio" to { v -> Box(Modifier.fillMaxWidth().aspectRatio(1f / v)) { Text("a") } },
    "aspectRatio from the height" to { v -> Box(Modifier.height(500.dp).aspectRatio(v, matchHeightConstraintsFirst = true)) { Text("a") } },
    "aspectRatio in a height of its content" to { v -> Box(Modifier.height(IntrinsicSize.Min).aspectRatio(1f / v)) { Text("a") } },
    "windowInsetsTopHeight" to { v -> Box(Modifier.windowInsetsTopHeight(WindowInsets(top = v.dp))) },
    "windowInsetsBottomHeight in pixels" to { v -> Box(Modifier.windowInsetsBottomHeight(WindowInsets(bottom = v.toInt()))) },
    "windowInsetsStartWidth" to { v -> Box(Modifier.windowInsetsStartWidth(WindowInsets(left = v.dp))) },
    "windowInsetsPadding" to { v -> Box(Modifier.windowInsetsPadding(WindowInsets(v.dp, v.dp, v.dp, v.dp))) { Text("a") } },
    "windowInsetsPadding of added insets" to { v ->
      val some = WindowInsets(top = v.toInt(), bottom = v.toInt())
      Box(Modifier.windowInsetsPadding(some.add(some).add(some))) { Text("a") }
    },
    "windowInsetsTopHeight of many insets" to { v ->
      val some = WindowInsets(top = v.toInt())
      Box(Modifier.windowInsetsTopHeight((1..20).fold(some) { sum, _ -> sum.add(some) }))
    },
    "insets as padding values" to { v -> Box(Modifier.padding(WindowInsets(top = v.dp).asPaddingValues())) { Text("a") } },
    "lines with a line height in em" to { v -> Text("a\n".repeat(12), fontSize = v.sp, lineHeight = v.em) },
    "spans in spans, in em" to { v ->
      val span = SpanStyle(fontSize = v.em)
      Text(buildAnnotatedString { withStyle(span) { withStyle(span) { withStyle(span) { append("font") } } } })
    },
    "a placeholder" to { v -> Inline(v.sp) },
    "a placeholder in em" to { v -> Inline(v.em) },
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
          } catch (_: SerializationException) {
            // A ratio or an inset that is no number: the guest's own encoder refuses it, so it never comes to the host.
            assertTrue(value.isNaN(), "$name($value) is not sent")
          } catch (e: Throwable) {
            thrown += "$name($value): ${e::class.simpleName}: ${e.message?.take(110)}"
          }
        }
      }
      // The largest size there is, on the densest screen, with the largest text a phone offers.
      for (name in listOf("size", "width", "height", "requiredSize", "padding", "windowInsetsPadding", "a placeholder", "a placeholder in em")) {
        try {
          draw(5f, fontScale = 2f) { places.first { it.first == name }.second(1e6f) }
        } catch (e: Throwable) {
          thrown += "$name at density 5: ${e.message?.take(110)}"
        }
      }
    }
    assertTrue(thrown.isEmpty(), "${thrown.size} throw:\n" + thrown.joinToString("\n"))
  }

  /**
   * `Infinity` means something in the size modifiers only, where nothing changes; anywhere else it is as any other length that is too
   * large. The test's guest cannot write one, so these are the modifiers as the host reads them.
   */
  @Test fun infinityEndsNoHost() {
    val thrown = mutableListOf<String>()
    quietly {
      for (v in listOf(Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) {
        for ((name, modifier) in modifiersOf(GuestDp(v))) {
          try {
            drawNative { NativeBox(NativeModifier.applyGenerated(modifier, null)) }
          } catch (e: Throwable) {
            thrown += "$name($v): ${e.message?.take(110)}"
          }
        }
      }
    }
    assertTrue(thrown.isEmpty(), "${thrown.size} throw:\n" + thrown.joinToString("\n"))
  }

  private fun modifiersOf(long: GuestDp): Map<String, Modifier> = mapOf(
    "padding, top only" to object : GenPadding3 {
      override val start = GuestDp(0f)
      override val top = long
      override val end = GuestDp(0f)
      override val bottom = GuestDp(0f)
    },
    "padding" to object : GenPadding1 {
      override val all = long
    },
    "offset" to object : GenOffset1 {
      override val x = long
      override val y = long
    },
    "defaultMinSize" to object : GenDefaultMinSize1 {
      override val minWidth = long
      override val minHeight = long
    },
    "size" to object : GenSize1 {
      override val size = long
    },
    "requiredHeight" to object : GenRequiredHeight1 {
      override val height = long
    },
    "heightIn" to object : GenHeightIn1 {
      override val min = long
      override val max = long
    },
  )

  /** The two ends of the animation are ordinary; a keyframe between them is not. */
  @Test fun aHugeKeyframeEndsNoHost() {
    val said = mutableListOf<String>()
    quietly(said::add) {
      runComposeUiTest {
        mainClock.autoAdvance = false
        val tall = mutableStateOf(false)
        val host = guestOnHost {
          Column(Modifier.verticalScroll(rememberScrollState())) {
            val height by animateDpAsState(
              if (tall.value) 60.dp else 40.dp,
              keyframes {
                durationMillis = 300
                1e6f.dp at 100
              },
            )
            Box(Modifier.width(40.dp).height(height))
          }
        }
        try {
          setContent { CompositionLocalProvider(LocalDensity provides Density(3f)) { MaterialTheme { host.root.Render(null) } } }
          mainClock.advanceTimeByFrame()
          tall.value = true
          Snapshot.sendApplyNotifications()
          host.pump()
          repeat(12) {
            mainClock.advanceTimeBy(32)
            onRoot().captureToImage()
          }
        } finally {
          host.close()
        }
      }
    }
    assertEquals(1, said.size, said.joinToString("\n"))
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
      // Every ratio whose size fits, in a height that is given (500 dp) and one that is not, and in one the ratio cannot keep to.
      for (ratio in listOf(0.01f, 0.3f, 1f, 1.5f, 16f / 9f, 40f)) {
        for (heightFirst in listOf(false, true)) {
          for (around in listOf<NativeModifier.() -> NativeModifier>({ this }, { nativeHeight(500.nativeDp) }, { nativeSize(90.nativeDp, 70.nativeDp) })) {
            assertEquals(
              sizeOf { around().nativeAspectRatio(ratio, heightFirst) },
              sizeOf { around().limitedAspectRatio(ratio, heightFirst) },
              "aspectRatio($ratio, $heightFirst)",
            )
          }
        }
      }
      for (v in listOf(Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, -20f, 50_000f)) assertEquals(NativeDp(v), GuestDp(v).toComposeSize())
      for (v in listOf(-20f, 50_000f)) assertEquals(NativeDp(v), GuestDp(v).toCompose())
      assertTrue(GuestDp(Float.NaN).toCompose().value.isNaN())
      assertTrue(GuestDp(Float.NaN).toComposeSize().value.isNaN())
      assertEquals(1_000.nativeSp, 1_000.sp.toCompose())
      assertEquals(10.nativeEm, 10.em.toCompose())
      // Added insets, one of them below zero, as Compose adds them.
      var padded = IntSize.Zero
      drawNative {
        val insets = WindowInsets(top = 40.dp, left = 6.dp).add(WindowInsets(top = (-8).dp)).toCompose()
        NativeBox(NativeModifier.onSizeChanged { padded = it }.nativeWindowInsetsPadding(insets).nativeSize(10.nativeDp))
      }
      assertEquals(IntSize(48, 126), padded)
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

  @Composable
  private fun Inline(size: TextUnit) {
    val inline = InlineTextContent(Placeholder(size, size, PlaceholderVerticalAlign.Center)) { Box(Modifier.fillMaxSize()) }
    Text(buildAnnotatedString { appendInlineContent("box", "[box]") }, fontSize = 100.sp, inlineContent = mapOf("box" to inline))
  }

  private fun draw(density: Float, fontScale: Float = 1f, content: @Composable () -> Unit) = runComposeUiTest {
    val host = guestOnHost { Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp)) { content() } }
    try {
      setContent { CompositionLocalProvider(LocalDensity provides Density(density, fontScale)) { MaterialTheme { host.root.Render(null) } } }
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
