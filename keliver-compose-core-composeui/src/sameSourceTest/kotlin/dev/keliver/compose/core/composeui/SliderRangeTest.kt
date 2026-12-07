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
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.core.composeui.sliderrange.guest.SliderRangePanel as GuestSliderRangePanel
import dev.keliver.compose.core.composeui.sliderrange.native.SliderRangePanel as NativeSliderRangePanel
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * MS4-17c (design §30.1): `Slider(valueRange = 0f..100f, steps = 3)` and `RangeSlider(value = 20f..60f)` draw the
 * same pixels as native Compose at rest, and a drag on the real host slider reaches the guest as a value inside the
 * range that lies on a step (0, 25, 50, 75, 100); the range slider's values are ranges inside `0f..100f`.
 */
@OptIn(ExperimentalTestApi::class)
class SliderRangeTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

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

  private val progress = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)

  @Test fun samePixelsAtRestWithAValueRange() = runComposeUiTest {
    samePixels { }
    Unit
  }

  @Test fun aSliderDragSendsValuesInTheRangeThatSnapToTheSteps() = runComposeUiTest {
    val events = mutableListOf<String>()
    val host = samePixels { events += it }
    onAllNodes(progress)[0].performTouchInput {
      down(Offset(width * 0.1f, centerY))
      moveTo(Offset(width * 0.4f, centerY))
      moveTo(Offset(width * 0.7f, centerY))
      moveTo(Offset(width * 0.9f, centerY))
      up()
    }
    waitForIdle()
    pump(host, 8)
    val values = events.filter { it.startsWith("slider:") }.map { it.removePrefix("slider:").toFloat() }
    assertTrue(values.isNotEmpty(), "the drag sent no value: $events")
    for (v in values) {
      assertTrue(v in 0f..100f, "$v is outside 0f..100f: $events")
      assertTrue(v % 25f == 0f, "$v is not on a step of 25: $events")
    }
    // The drag ends near the right end: the last value is in the upper half, which the old 0f..1f stub could not send.
    assertTrue(values.last() >= 50f, "the last value was ${values.last()}: $events")
    assertEquals("slider-finished", events.last { !it.startsWith("range:") }, events.toString())
  }

  @Test fun aRangeSliderDragSendsRangesInsideTheValueRange() = runComposeUiTest {
    val events = mutableListOf<String>()
    val host = samePixels { events += it }
    // The first node is the slider; the range slider's thumbs follow.
    onAllNodes(progress)[1].performTouchInput {
      down(center)
      moveBy(Offset(width * 0.1f, 0f))
      moveBy(Offset(width * 0.1f, 0f))
      up()
    }
    waitForIdle()
    pump(host, 8)
    val ranges = events.filter { it.startsWith("range:") }.map { e ->
      val (a, b) = e.removePrefix("range:").split("..")
      a.toFloat()..b.toFloat()
    }
    assertTrue(ranges.isNotEmpty(), "the drag sent no range: $events")
    for (r in ranges) assertTrue(r.start >= 0f && r.endInclusive <= 100f && r.start <= r.endInclusive, "$r is not inside 0f..100f: $events")
  }
}
