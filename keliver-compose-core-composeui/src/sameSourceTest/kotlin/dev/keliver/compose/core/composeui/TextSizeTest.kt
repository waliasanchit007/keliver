/*
 * Copyright (C) 2027 Keliver contributors.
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
@file:OptIn(ExperimentalTestApi::class, ExperimentalKeliverHostFeaturesApi::class, KeliverGeneratedApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.core.composeui.textsize.guest.AutoSizePanel as GuestAutoSizePanel
import dev.keliver.compose.core.composeui.textsize.guest.CappedPanel as GuestCappedPanel
import dev.keliver.compose.core.composeui.textsize.guest.DialogPanel as GuestDialogPanel
import dev.keliver.compose.core.composeui.textsize.guest.DrawingPanel as GuestDrawingPanel
import dev.keliver.compose.core.composeui.textsize.guest.MenuPanel as GuestMenuPanel
import dev.keliver.compose.core.composeui.textsize.guest.SlotsPanel as GuestSlotsPanel
import dev.keliver.compose.core.composeui.textsize.native.AutoSizePanel as NativeAutoSizePanel
import dev.keliver.compose.core.composeui.textsize.native.CappedPanel as NativeCappedPanel
import dev.keliver.compose.core.composeui.textsize.native.DialogPanel as NativeDialogPanel
import dev.keliver.compose.core.composeui.textsize.native.DrawingPanel as NativeDrawingPanel
import dev.keliver.compose.core.composeui.textsize.native.MenuPanel as NativeMenuPanel
import dev.keliver.compose.core.composeui.textsize.native.SlotsPanel as NativeSlotsPanel
import dev.keliver.compose.foundation.layout.Box as GuestBox
import dev.keliver.compose.foundation.layout.Column as GuestColumn
import dev.keliver.compose.foundation.layout.size as guestSize
import dev.keliver.compose.foundation.text.BasicText as GuestBasicText
import dev.keliver.compose.foundation.text.TextAutoSize as GuestTextAutoSize
import dev.keliver.compose.material3.Text as GuestText
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.compose.ui.platform.LocalDensity as GuestLocalDensity
import dev.keliver.compose.ui.platform.testTag as guestTestTag
import dev.keliver.compose.ui.unit.Density as GuestDensity
import dev.keliver.compose.ui.unit.TextUnit as GuestTextUnit
import dev.keliver.compose.ui.unit.dp as guestDp
import dev.keliver.compose.ui.unit.em as guestEm
import dev.keliver.compose.ui.unit.sp as guestSp
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.WireMismatches
import dev.keliver.ui.UiConfiguration
import kotlin.math.roundToInt
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * A density for a part of the screen (`LocalDensity provides …`) and text that picks its own size (`autoSize`),
 * docs/COMPOSE_GENERATOR_DESIGN.md §61. The panels of `textsize/guest` differ from `textsize/native` in their imports only
 * (`SameSourceFilesTest`) and draw the same pixels, at a large text size and after the user changes it. A host that declares neither
 * feature (every 0.5.0 one) is sent neither.
 */
class TextSizeTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  /** The whole scene (a dialog is a layer of its own) at font scale 1.8, and after the user set 1. */
  private fun pictures(guest: (@Composable () -> Unit)?, native: @Composable () -> Unit): Pair<ImageBitmap, ImageBitmap> {
    var large: ImageBitmap? = null
    var normal: ImageBitmap? = null
    runSkikoComposeUiTest(size = Size(WIDTH, HEIGHT), density = Density(DENSITY)) {
      mainClock.autoAdvance = false
      var fontScale by mutableStateOf(1.8f)
      val flow = MutableStateFlow(UiConfiguration(density = DENSITY.toDouble(), fontScale = 1.8))
      val host = guest?.let { panel ->
        guestOnHost(uiConfigurations = flow) { CompositionLocalProvider(LocalHostFeatures provides ALL) { panel() } }.also { hosts += it }
      }
      setContent {
        CompositionLocalProvider(LocalDensity provides Density(DENSITY, fontScale)) {
          MaterialTheme {
            val snapshot = themeSnapshot()
            val scale = fontScale
            SideEffect { flow.value = UiConfiguration(density = DENSITY.toDouble(), fontScale = scale.toDouble(), theme = snapshot) }
            Box(Modifier.fillMaxSize()) { if (host != null) host.root.Render(null) else native() }
          }
        }
      }
      fun settle() = repeat(FRAMES) {
        mainClock.advanceTimeByFrame()
        host?.pump(mainClock.currentTime * 1_000_000)
        waitForIdle()
      }
      settle()
      large = captureToImage()
      fontScale = 1f
      settle()
      normal = captureToImage()
    }
    return large!! to normal!!
  }

  /** [uncapped] is the same panel without what is tested: Compose draws it differently, so the comparison sees the feature. */
  private fun same(name: String, guest: @Composable () -> Unit, native: @Composable () -> Unit, uncapped: @Composable () -> Unit) {
    val expected = pictures(null, native)
    val actual = pictures(guest, native)
    saveImage("text-size/$name-native-large.png", expected.first)
    saveImage("text-size/$name-guest-large.png", actual.first)
    saveImage("text-size/$name-native-normal.png", expected.second)
    saveImage("text-size/$name-guest-normal.png", actual.second)
    assertNotEquals(0, differingPixels(expected.first, pictures(null, uncapped).first, "text-size/$name-uncapped.png"), "$name: the cap is visible in Compose")
    assertEquals(0, differingPixels(expected.first, actual.first, "text-size/$name-diff-large.png"), "$name, font scale 1.8: pixels that differ from Compose")
    assertEquals(0, differingPixels(expected.second, actual.second, "text-size/$name-diff-normal.png"), "$name, font scale 1: pixels that differ from Compose")
  }

  @Test fun aCappedPartOfAPageDrawsAsInCompose() = same("capped", { GuestCappedPanel(CAP) }, { NativeCappedPanel(CAP) }, { NativeCappedPanel(NO_CAP) })

  @Test fun theDensityHoldsInSlotsAndListsAndNestedScopes() = same("slots", { GuestSlotsPanel(CAP) }, { NativeSlotsPanel(CAP) }, { NativeSlotsPanel(NO_CAP) })

  @Test fun aDrawingMeasuresWithTheDensityAroundIt() = same("drawing", { GuestDrawingPanel(CAP) }, { NativeDrawingPanel(CAP) }, { NativeDrawingPanel(NO_CAP) })

  @Test fun theDensityHoldsInADialog() = same("dialog", { GuestDialogPanel(CAP) }, { NativeDialogPanel(CAP) }, { NativeDialogPanel(NO_CAP) })

  @Test fun theDensityHoldsInAMenu() = same("menu", { GuestMenuPanel(CAP) }, { NativeMenuPanel(CAP) }, { NativeMenuPanel(NO_CAP) })

  @Test fun textPicksItsSizeAsInCompose() = same("auto-size", { GuestAutoSizePanel(CAP) }, { NativeAutoSizePanel(CAP) }, { NativeAutoSizePanel(NO_CAP) })

  private fun ComposeUiTest.settle(host: GuestOnHost) {
    repeat(8) {
      waitForIdle()
      host.pump()
    }
    waitForIdle()
  }

  private fun ComposeUiTest.textOf(tag: String): String =
    onNodeWithTag(tag).fetchSemanticsNode().config[SemanticsProperties.Text].single().text

  private fun ComposeUiTest.heightOf(tag: String): Int = onNodeWithTag(tag).fetchSemanticsNode().size.height

  /** A panel's texts on a host that declares [features]: their heights, the font scale the code read, and what was sent. */
  private fun onHostWith(features: Set<String>, check: ComposeUiTest.(GuestOnHost) -> Unit) = runSkikoComposeUiTest(size = Size(400f, 600f), density = Density(1f, 2f)) {
    val host = guestOnHost(uiConfigurations = MutableStateFlow(UiConfiguration(fontScale = 2.0))) {
      CompositionLocalProvider(LocalHostFeatures provides features) {
        GuestColumn {
          GuestText("Ab", GuestModifier.guestTestTag("around"))
          val d = GuestLocalDensity.current
          CompositionLocalProvider(GuestLocalDensity provides GuestDensity(d.density, d.fontScale.coerceAtMost(1f))) {
            GuestText("Ab", GuestModifier.guestTestTag("capped"))
            val inside = GuestLocalDensity.current
            val px = remember(inside) { with(inside) { 8.guestDp.toPx() } }
            GuestText("${inside.fontScale} $px", GuestModifier.guestTestTag("read"))
          }
          GuestText("Ab", GuestModifier.guestTestTag("auto"), autoSize = GuestTextAutoSize.StepBased(maxFontSize = 8.guestSp, minFontSize = 4.guestSp))
          GuestBasicText("Ab", GuestModifier.guestTestTag("basic"), autoSize = GuestTextAutoSize.StepBased(maxFontSize = 8.guestSp, minFontSize = 4.guestSp))
        }
      }
    }.also { hosts += it }
    setContent { host.root.Render(null) }
    settle(host)
    check(host)
  }

  @Test fun aHostWithTheFeaturesMeasuresWithThem() = onHostWith(ALL) { host ->
    assertEquals("1.0 8.0", textOf("read"))
    assertTrue(heightOf("capped") < heightOf("around"), "capped ${heightOf("capped")}, around ${heightOf("around")}")
    // 8.sp at the host's own font scale of 2, against the style's size.
    for (tag in listOf("auto", "basic")) assertTrue(heightOf(tag) < heightOf("around"), "$tag ${heightOf(tag)}, around ${heightOf("around")}")
    val wire = host.wire.joinToString()
    assertTrue("\"density\"" in wire && "\"autoSize\"" in wire, wire)
  }

  /** Every 0.5.0 host: nothing new is sent, and what the code reads is what the host lays out with. */
  @Test fun aHostWithoutTheFeaturesIsSentNothingNew() = onHostWith(emptySet()) { host ->
    assertEquals("2.0 8.0", textOf("read"))
    assertEquals(heightOf("around"), heightOf("capped"))
    assertEquals(heightOf("around"), heightOf("auto"))
    val wire = host.wire.joinToString()
    assertTrue("\"density\"" !in wire && "\"autoSize\"" !in wire, wire)
  }

  /**
   * A density no layout can hold: what the code reads is what the host draws with, whether that is the nearest one it can hold or, for a
   * value that is no density, the one around. A box of 10 dp says what the host used.
   */
  @Test fun theCodeReadsTheDensityTheHostDrawsWith() {
    val around = 3.5f to 1f
    val cases = listOf(
      (2f to 1.2f) to (2f to 1.2f),
      (7f to 1f) to (5f to 1f),
      (0.01f to 99f) to (0.5f to 5f),
      (3.5f to 0f) to around,
      (-1f to 1f) to around,
      (Float.NaN to 1f) to around,
      (3.5f to Float.POSITIVE_INFINITY) to around,
    )
    val seen = cases.map { (asked, _) ->
      var read: Pair<Float, Float>? = null
      var drawn = 0
      val failure = runCatching {
        runSkikoComposeUiTest(size = Size(600f, 600f), density = Density(3.5f)) {
          val host = guestOnHost(density = 3.5) {
            CompositionLocalProvider(LocalHostFeatures provides ALL) {
              CompositionLocalProvider(GuestLocalDensity provides GuestDensity(asked.first, asked.second)) {
                read = GuestLocalDensity.current.let { it.density to it.fontScale }
                GuestBox(GuestModifier.guestSize(10.guestDp).guestTestTag("t")) {}
              }
            }
          }.also { hosts += it }
          setContent { host.root.Render(null) }
          settle(host)
          drawn = heightOf("t")
        }
      }.exceptionOrNull()
      Triple(read, drawn, failure?.toString())
    }
    assertEquals(cases.map { (_, used) -> Triple(used, (10 * used.first).roundToInt(), null) }, seen)
  }

  /** What a host cannot do is said once in the guest's log, not once for each row that asks for it. */
  @Test fun whatIsNotSentIsSaidOnce() {
    val said = mutableListOf<String>()
    val before = WireMismatches.sink
    WireMismatches.reset()
    try {
      val host = guestOnHost {
        WireMismatches.sink = { said += it }
        GuestColumn {
          repeat(20) {
            CompositionLocalProvider(GuestLocalDensity provides GuestDensity(1f, 1f)) { GuestText("Ab", autoSize = GuestTextAutoSize.StepBased()) }
          }
        }
      }.also { hosts += it }
      host.pump()
    } finally {
      WireMismatches.sink = before
      WireMismatches.reset()
    }
    assertEquals(1, said.count { KeliverHostFeatures.DENSITY_SCOPE_1 in it }, said.toString())
    assertEquals(1, said.count { KeliverHostFeatures.TEXT_AUTO_SIZE_1 in it }, said.toString())
  }

  /** Sizes Compose refuses when the value is made or when it is laid out: the text is drawn all the same, and the screen goes on. */
  @Test fun aSizeComposeRefusesDoesNotEndTheScreen() {
    val styleInEm = dev.keliver.compose.ui.text.TextStyle(fontSize = 2.guestEm)
    val cases: List<Pair<String, @Composable () -> Unit>> = listOf(
      "em bounds" to { GuestText("Ab", GuestModifier.guestTestTag("t"), autoSize = GuestTextAutoSize.StepBased(1.guestEm, 2.guestEm)) },
      "an em step" to { GuestText("Ab", GuestModifier.guestTestTag("t"), autoSize = GuestTextAutoSize.StepBased(stepSize = 0.1.guestEm)) },
      "no minimum" to { GuestText("Ab", GuestModifier.guestTestTag("t"), autoSize = GuestTextAutoSize.StepBased(minFontSize = GuestTextUnit.Unspecified)) },
      "a negative minimum" to { GuestText("Ab", GuestModifier.guestTestTag("t"), autoSize = GuestTextAutoSize.StepBased((-4).guestSp, 10.guestSp)) },
      "crossed bounds" to { GuestText("Ab", GuestModifier.guestTestTag("t"), autoSize = GuestTextAutoSize.StepBased(20.guestSp, 10.guestSp)) },
      "no step" to { GuestText("Ab", GuestModifier.guestTestTag("t"), autoSize = GuestTextAutoSize.StepBased(stepSize = 0.guestSp)) },
      "a tiny step" to { GuestText("Ab", GuestModifier.guestTestTag("t"), autoSize = GuestTextAutoSize.StepBased(1.guestSp, 5000.guestSp, 0.0001.guestSp)) },
      "a huge maximum" to { GuestText("Ab", GuestModifier.guestTestTag("t"), autoSize = GuestTextAutoSize.StepBased(maxFontSize = 1e9.guestSp)) },
      "a style in em" to { GuestBasicText("Ab", GuestModifier.guestTestTag("t"), style = styleInEm, autoSize = GuestTextAutoSize.StepBased()) },
      "a style in em, em bounds" to { GuestBasicText("Ab", GuestModifier.guestTestTag("t"), style = styleInEm, autoSize = GuestTextAutoSize.StepBased(1.guestEm, 2.guestEm)) },
    )
    val failed = cases.mapNotNull { (name, text) ->
      runCatching {
        runSkikoComposeUiTest(size = Size(400f, 300f), density = Density(1f)) {
          val host = guestOnHost { CompositionLocalProvider(LocalHostFeatures provides ALL) { GuestColumn { text() } } }.also { hosts += it }
          setContent { host.root.Render(null) }
          settle(host)
          assertTrue(heightOf("t") > 0, "nothing is drawn")
        }
      }.exceptionOrNull()?.let { "$name: $it" }
    }
    assertEquals(emptyList(), failed)
  }

  private companion object {
    val ALL = setOf(KeliverHostFeatures.RECORDED_DRAW_1, KeliverHostFeatures.DENSITY_SCOPE_1, KeliverHostFeatures.TEXT_AUTO_SIZE_1)
    const val CAP = 1.2f
    const val NO_CAP = 9f
    const val DENSITY = 1.5f
    const val WIDTH = 600f
    const val HEIGHT = 1100f
    const val FRAMES = 60
  }
}
