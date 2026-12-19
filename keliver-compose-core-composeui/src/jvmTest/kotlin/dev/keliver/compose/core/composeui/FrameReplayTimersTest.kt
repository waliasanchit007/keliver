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

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import dev.keliver.compose.animation.core.AnimatedRef
import dev.keliver.compose.animation.core.RepeatMode
import dev.keliver.compose.animation.core.infiniteRepeatable
import dev.keliver.compose.animation.core.tween
import dev.keliver.compose.animation.core.wire
import dev.keliver.compose.core.modifier.ExtraAnimated
import dev.keliver.widget.KeliverFrameWidgetApi
import dev.keliver.widget.compose.LocalFrameReplay
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlinx.serialization.json.JsonPrimitive

/**
 * MS4-36 slice 2c, item (9): timer-driven widgets. A value that follows an infinite transition (an `ExtraAnimated` reference
 * with `infiniteTo`, which is also what a `PerFrameForm`'s input animation reads through `animatedFloatState`) is HELD at the
 * value the guest sent while it is drawn from a stored frame: a replayed frame is inert, and a loop that ran in it would
 * start at the replay and again at the hand-off. The live host still runs the loop. (An indeterminate progress indicator is
 * Material's own loop and cannot be held: it is an accepted, listed difference, `ProductCorpusFrameGateTest`.)
 */
@OptIn(ExperimentalTestApi::class, KeliverFrameWidgetApi::class)
class FrameReplayTimersTest {
  private val loop = AnimatedRef(
    id = 1,
    spec = infiniteRepeatable(tween<Float>(400, easing = dev.keliver.compose.animation.core.LinearEasing), RepeatMode.Reverse).wire,
    infiniteTo = JsonPrimitive(1f),
  )

  private fun animated(name: String, reference: AnimatedRef): ExtraAnimated = object : ExtraAnimated {
    override val param: String get() = name
    override val ref: AnimatedRef get() = reference
    override val label: String get() = ""
  }

  /** The value `animated` reads, sampled after [advanceMillis] of frame time, in a live or a replayed composition. */
  private fun floatAfter(replay: Boolean, advanceMillis: Long): Float {
    var seen = Float.NaN
    runComposeUiTest {
      mainClock.autoAdvance = false
      setContent {
        CompositionLocalProvider(LocalFrameReplay provides replay) {
          seen = 0.2f.animated(listOf(animated("alpha", loop)), "alpha")
        }
      }
      mainClock.advanceTimeBy(advanceMillis)
      waitForIdle()
    }
    return seen
  }

  @Test fun aLiveInfiniteLoopRuns() {
    assertNotEquals(0.2f, floatAfter(replay = false, advanceMillis = 200), "the live loop has moved off its start")
  }

  @Test fun aReplayedInfiniteLoopIsHeldAtItsStart() {
    assertEquals(0.2f, floatAfter(replay = true, advanceMillis = 200), "the value the guest sent, not a loop that started at the replay")
    assertEquals(0.2f, floatAfter(replay = true, advanceMillis = 1000))
  }

  @Test fun aReplayedInfiniteColorIsHeldAtItsStart() {
    val colorLoop = AnimatedRef(
      id = 2,
      spec = infiniteRepeatable(tween<Color>(400, easing = dev.keliver.compose.animation.core.LinearEasing), RepeatMode.Reverse).wire,
      infiniteTo = JsonPrimitive(Color.Blue.value.toString()),
    )
    var live = Color.Unspecified
    var replayed = Color.Unspecified
    for (replay in listOf(false, true)) {
      runComposeUiTest {
        mainClock.autoAdvance = false
        var seen = Color.Unspecified
        setContent {
          CompositionLocalProvider(LocalFrameReplay provides replay) {
            seen = Color.Red.animated(listOf(animated("color", colorLoop)), "color")
          }
        }
        mainClock.advanceTimeBy(200)
        waitForIdle()
        if (replay) replayed = seen else live = seen
      }
    }
    assertNotEquals(Color.Red, live, "the live loop has moved")
    assertEquals(Color.Red, replayed, "the replayed one is held at the guest's colour")
  }
}
