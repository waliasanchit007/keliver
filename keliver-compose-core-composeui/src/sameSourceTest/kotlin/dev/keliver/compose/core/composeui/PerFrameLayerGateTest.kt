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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.core.composeui.samples.guest.PerFrameDensityPanel as GuestPerFrameDensityPanel
import dev.keliver.compose.core.composeui.samples.guest.PerFrameLayerPanel as GuestPerFrameLayerPanel
import dev.keliver.compose.core.composeui.samples.native.PerFrameDensityPanel as NativePerFrameDensityPanel
import dev.keliver.compose.core.composeui.samples.native.PerFrameLayerPanel as NativePerFrameLayerPanel
import dev.keliver.compose.hostDensity
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * MS4-51b slice 2b's gate (docs/COMPOSE_GENERATOR_DESIGN.md §37.2), native Compose and the guest side by side, frame by frame
 * on the test's (stopped) clock, as [PerFrameTest]: `graphicsLayer {}`'s layer-phase setters follow an animated value (alpha,
 * translation, scale, rotation; a constant setter beside a followed one), and `Density`'s members inside `offset { }` at a
 * density other than 1. Every captured frame must be identical, and nothing may cross the bridge while the input moves.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalKeliverHostFeaturesApi::class, KeliverGeneratedApi::class, RedwoodCodegenApi::class)
class PerFrameLayerGateTest {
  private val guests = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    guests.forEach { it.close() }
    guests.clear()
    // The guest composition sets the process-wide host density; leave it as the other tests expect (1).
    Snapshot.withMutableSnapshot { hostDensity = 1f }
  }

  private fun ComposeUiTest.pumpAt(host: GuestOnHost) = host.pump(mainClock.currentTime * 1_000_000)

  private fun ComposeUiTest.mount(host: GuestOnHost, density: Float, native: @Composable () -> Unit) {
    setContent {
      CompositionLocalProvider(LocalDensity provides Density(density)) {
        MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF6750A4))) {
          Row {
            Box(Modifier.size(200.dp, 240.dp).testTag("native")) { native() }
            Box(Modifier.size(200.dp, 240.dp).testTag("guest")) { host.root.Render(null) }
          }
        }
      }
    }
    repeat(3) {
      mainClock.advanceTimeByFrame()
      pumpAt(host)
    }
  }

  private fun ComposeUiTest.compare(label: String, frames: MutableList<Pair<String, Int>>) {
    val native = onNodeWithTag("native").captureToImage()
    val guest = onNodeWithTag("guest").captureToImage()
    frames += label to differingPixels(native, guest, "ms4-51b/$label-diff.png")
  }

  private fun ComposeUiTest.everyFrame(host: GuestOnHost, untilMs: Long, frames: MutableList<Pair<String, Int>>, prefix: String) {
    var at = 0L
    while (at < untilMs) {
      mainClock.advanceTimeByFrame()
      at += 16
      pumpAt(host)
      compare("$prefix-${at}ms", frames)
    }
  }

  private fun assertAllEqual(frames: List<Pair<String, Int>>) =
    assertEquals(frames.map { it.first to 0 }, frames, "pixels that differ between native Compose and the guest, by frame")

  private fun ComposeUiTest.slot(content: @Composable () -> Unit) = setContent {
    MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF6750A4))) {
      Box(Modifier.size(200.dp, 240.dp).testTag("slot")) { content() }
    }
  }

  /**
   * Native Compose and the guest each in their OWN session at the window's origin, as [PerFrameTest]'s progress gate: Skia
   * shades the antialiased edges of a rotated layer by where in the window it is drawn, so two panels side by side in one
   * window differ on their own (40 of 61 frames, 1/255 steps at the rotated box's edges, found while building this gate).
   */
  @Test fun layerSettersFollowAnAnimatedValueFrameByFrameAndSendNothingWhileItRuns() {
    val frames = 30
    val nativeShots = mutableListOf<ImageBitmap>()
    runComposeUiTest {
      mainClock.autoAdvance = false
      val moved = mutableStateOf(false)
      slot { NativePerFrameLayerPanel(moved.value) }
      repeat(3) { mainClock.advanceTimeByFrame() }
      nativeShots += onNodeWithTag("slot").captureToImage()
      for (target in listOf(true, false)) {
        moved.value = target
        Snapshot.sendApplyNotifications()
        repeat(frames) {
          mainClock.advanceTimeByFrame()
          nativeShots += onNodeWithTag("slot").captureToImage()
        }
      }
    }
    val guestShots = mutableListOf<ImageBitmap>()
    var batchesWhileAnimating = -1
    var wire = emptyList<String>()
    runComposeUiTest {
      mainClock.autoAdvance = false
      val moved = mutableStateOf(false)
      // A host that renders recorded draw scopes (graphicsLayer's tag), in its debug build.
      val features = setOf(KeliverHostFeatures.RECORDED_DRAW_1, KeliverHostFeatures.ANIMATION_AUDIT_1)
      val host = guestOnHost { CompositionLocalProvider(LocalHostFeatures provides features) { GuestPerFrameLayerPanel(moved.value) } }.also(guests::add)
      slot { host.root.Render(null) }
      repeat(3) {
        mainClock.advanceTimeByFrame()
        pumpAt(host)
      }
      guestShots += onNodeWithTag("slot").captureToImage()
      val atRest = host.wire.joinToString("\n")
      var animating = 0
      for (target in listOf(true, false)) {
        moved.value = target
        Snapshot.sendApplyNotifications()
        pumpAt(host)
        val before = host.wire.size
        repeat(frames) {
          mainClock.advanceTimeByFrame()
          pumpAt(host)
          guestShots += onNodeWithTag("slot").captureToImage()
        }
        animating += host.wire.size - before
      }
      batchesWhileAnimating = animating
      wire = host.wire.toList()
      check(atRest.isNotEmpty())
      host.close()
      waitForIdle()
    }
    // The forms crossed: a version-2 layer form per box; the constant alpha of the third box is not in its form.
    val all = wire.joinToString("\n").replace("\\\"", "\"")
    for (m in Regex(""""form":(\{.*?"fb":\[[^\]]*]\})""").findAll(all)) println("MS4-51b gate, graphicsLayer form: ${m.value}")
    assertTrue("\"ctor\":\"Layer:alpha,translationX\"" in all, "the first box's layer form: $all")
    assertTrue("\"ctor\":\"Layer:scaleX,scaleY,rotationZ\"" in all, "the second box's layer form: $all")
    assertTrue("\"ctor\":\"Layer:translationY\"" in all && "Layer:alpha,translationY" !in all, "the third box's form leaves its constant alpha out: $all")
    val result = nativeShots.indices.map { i ->
      val label = if (i == 0) "layer-start" else "layer-$i"
      label to differingPixels(nativeShots[i], guestShots[i], "ms4-51b/$label-diff.png")
    }
    println("MS4-51b gate, graphicsLayer: ${result.size} frames compared, ${result.count { it.second != 0 }} differ")
    assertTrue(differingPixels(nativeShots.first(), nativeShots[frames], "ms4-51b/layer-native-moved-diff.png") > 0, "native's panel animates")
    assertAllEqual(result)
    assertEquals(0, batchesWhileAnimating, "change batches that crossed the bridge while the host animated")
  }

  @Test fun densityMembersInAnOffsetFollowTheHostsDensityFrameByFrame() = runComposeUiTest {
    mainClock.autoAdvance = false
    val native = mutableStateOf(false)
    val guest = mutableStateOf(false)
    // 1.5625 = 25/16: 8.dp is 12.5 px, a tie that both sides must round the same way (and the boxes fit the window).
    val host = guestOnHost(density = 1.5625) { GuestPerFrameDensityPanel(guest.value) }.also(guests::add)
    mount(host, 1.5625f) { NativePerFrameDensityPanel(native.value) }
    val frames = mutableListOf<Pair<String, Int>>()
    compare("density-start", frames)
    native.value = true
    guest.value = true
    Snapshot.sendApplyNotifications()
    pumpAt(host)
    val wireAtStart = host.wire.size
    everyFrame(host, 480, frames, "density")
    println("MS4-51b gate, Density: ${frames.size} frames compared, ${frames.count { it.second != 0 }} differ")
    assertAllEqual(frames)
    assertEquals(0, host.wire.size - wireAtStart, "change batches that crossed the bridge while the host animated")
    // Close inside the test (the shimmer test of RetainedHostBackTest counts recomposers that still have work).
    host.close()
    waitForIdle()
  }
}
