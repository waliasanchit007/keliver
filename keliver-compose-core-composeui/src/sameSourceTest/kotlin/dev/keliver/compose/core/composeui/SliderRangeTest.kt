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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.core.composeui.sliderrange.guest.SliderRangePanel as GuestSliderRangePanel
import dev.keliver.compose.core.composeui.sliderrange.native.SliderRangePanel as NativeSliderRangePanel
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * MS4-17c (design §30.1): `Slider(valueRange = 0f..100f, steps = 3)` and `RangeSlider(value = 25f..75f, valueRange =
 * 0f..100f, steps = 3)` draw the same pixels as native Compose at rest, and the same drag on the real host slider sends
 * the guest the same events, in the same order, as native Compose's own callbacks (the bar of §30's text-field events):
 * values inside the range that lie on a step (0, 25, 50, 75, 100).
 */
@OptIn(ExperimentalTestApi::class)
class SliderRangeTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  private val progress = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)

  private fun ComposeUiTest.samePixels(onEvent: (String) -> Unit): GuestOnHost {
    val host = guestOnHost { GuestSliderRangePanel(onEvent = onEvent) }.also { hosts += it }
    var showGuest by mutableStateOf(false)
    setContent {
      MaterialTheme {
        Box(Modifier.size(360.dp, 240.dp).testTag("slot")) {
          if (showGuest) Box(Modifier.testTag("guest")) { host.root.Render(null) } else NativeSliderRangePanel(onEvent = {})
        }
      }
    }
    waitForIdle()
    val native = onNodeWithTag("slot").captureToImage()
    showGuest = true
    pump(host, 5)
    val guest = onNodeWithTag("slot").captureToImage()
    saveImage("ms4-17c/slider-range-native.png", native)
    saveImage("ms4-17c/slider-range-guest.png", guest)
    assertEquals(native.width to native.height, guest.width to guest.height, "sizes")
    assertEquals(0, differingPixels(native, guest, "ms4-17c/slider-range-diff.png"), "pixels that differ between native Compose and the generated guest")
    return host
  }

  private fun ComposeUiTest.pump(host: GuestOnHost, times: Int) {
    repeat(times) {
      waitForIdle()
      host.pump()
    }
    waitForIdle()
  }

  /** The same drag on the native panel (its callbacks record the events) and on the guest's, one test run each. */
  private class Drag(val node: Int, val gesture: TouchInjectionScope.() -> Unit)

  private fun nativeEvents(drag: Drag): List<String> {
    val events = mutableListOf<String>()
    runComposeUiTest {
      setContent {
        MaterialTheme { Box(Modifier.size(360.dp, 240.dp).testTag("slot")) { NativeSliderRangePanel(onEvent = { events += it }) } }
      }
      waitForIdle()
      onAllNodes(progress)[drag.node].performTouchInput(drag.gesture)
      waitForIdle()
    }
    return events
  }

  private fun guestEvents(drag: Drag): List<String> {
    val events = mutableListOf<String>()
    runComposeUiTest {
      val host = samePixels { events += it }
      events.clear()
      onAllNodes(progress)[drag.node].performTouchInput(drag.gesture)
      waitForIdle()
      pump(host, 8)
    }
    return events
  }

  /** One decimal, so 24.999998 and 25.0 are one value (the platforms' pixel maths differ in the last bits). */
  private fun normalized(event: String): String {
    val (kind, rest) = event.split(":", limit = 2).let { it[0] to it.getOrNull(1) }
    return when {
      rest == null -> kind
      ".." in rest -> kind + ":" + rest.split("..").joinToString("..") { (it.toFloat() * 10).roundToInt().toString() }
      else -> kind + ":" + (rest.toFloat() * 10).roundToInt()
    }
  }

  /**
   * Consecutive repeats of one event collapse. The guest's value is a message behind native Compose's state (design §30,
   * K13), so a slider that has not yet seen the guest's new value reports the same drag position once more; the
   * sequence of distinct values is the same.
   */
  private fun List<String>.collapsed(): List<String> = fold(mutableListOf()) { acc, e ->
    if (acc.lastOrNull() != e) acc += e
    acc
  }

  private fun onStep(v: Float) = abs(v / 25f - (v / 25f).roundToInt()) < 0.01f

  @Test fun samePixelsAtRestWithAValueRange() = runComposeUiTest {
    samePixels { }
    Unit
  }

  @Test fun aSliderDragSendsTheSameEventsAsNativeAndTheValuesSnapToTheSteps() {
    // The slider's thumb is the first progress node; the gesture is in absolute pixels, well above touch slop.
    val drag = Drag(0) {
      down(Offset(width * 0.1f, centerY))
      moveTo(Offset(width * 0.4f, centerY))
      moveTo(Offset(width * 0.7f, centerY))
      moveTo(Offset(width * 0.9f, centerY))
      up()
    }
    val native = nativeEvents(drag).filter { it.startsWith("slider") }
    val guest = guestEvents(drag).filter { it.startsWith("slider") }
    assertTrue(native.isNotEmpty(), "native Compose sent no event")
    assertEquals(native.map(::normalized).collapsed(), guest.map(::normalized).collapsed(), "the guest gets native Compose's events, in order: native $native, guest $guest")
    val values = guest.filter { it.startsWith("slider:") }.map { it.removePrefix("slider:").toFloat() }
    for (v in values) {
      assertTrue(v in 0f..100f, "$v is outside 0f..100f: $guest")
      assertTrue(onStep(v), "$v is not on a step of 25: $guest")
    }
    assertTrue(values.last() >= 50f, "the last value was ${values.last()}: $guest")
    assertEquals("slider-finished", guest.last(), guest.toString())
  }

  @Test fun aRangeSliderDragSendsTheSameEventsAsNativeAndMovesAnEndpointOntoAStep() {
    // The start thumb (the second progress node): three moves of 100 px, which is above touch slop at any density.
    val drag = Drag(1) {
      down(center)
      moveBy(Offset(100f, 0f))
      moveBy(Offset(100f, 0f))
      moveBy(Offset(100f, 0f))
      up()
    }
    val native = nativeEvents(drag).filter { it.startsWith("range:") }
    val guest = guestEvents(drag).filter { it.startsWith("range:") }
    assertTrue(native.isNotEmpty(), "native Compose sent no range")
    assertEquals(native.map(::normalized).collapsed(), guest.map(::normalized).collapsed(), "the guest gets native Compose's ranges, in order: native $native, guest $guest")
    val ranges = guest.map { e -> e.removePrefix("range:").split("..").let { it[0].toFloat()..it[1].toFloat() } }
    for (r in ranges) {
      assertTrue(r.start >= 0f && r.endInclusive <= 100f && r.start <= r.endInclusive, "$r is not inside 0f..100f: $guest")
      assertTrue(onStep(r.start) && onStep(r.endInclusive), "$r is not on a step of 25: $guest")
    }
    assertTrue(ranges.any { abs(it.start - 25f) > 0.5f || abs(it.endInclusive - 75f) > 0.5f }, "an endpoint moved: $guest")
  }
}
