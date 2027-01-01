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
@file:OptIn(KeliverGeneratedApi::class, ExperimentalKeliverHostFeaturesApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.animation.core.AnimationMismatches
import dev.keliver.compose.animation.core.animateFloatAsState
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.offset
import dev.keliver.compose.perframe.PerFrameProbeStats
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.graphicsLayer
import dev.keliver.compose.ui.unit.IntOffset
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.protocol.Change
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * Design §37.8: the next lambda at a place is probed against the form the place sends. A release build, the real guest runtime and
 * protocol; what is read is what travelled, and how often the lambdas ran.
 */
class PerFramePlaceFormTest {
  private val host = KindGuestHost()
  private val reports = mutableListOf<String>()
  private val oldSink = AnimationMismatches.sink

  @BeforeTest fun start() {
    PerFrameProbeStats.memoClear()
    AnimationMismatches.reset()
    AnimationMismatches.sink = { reports += it }
  }

  @AfterTest fun stop() {
    host.close()
    AnimationMismatches.sink = oldSink
    AnimationMismatches.reset()
  }

  private var callsBefore = 0L

  /** The lambda calls since the last time this was asked. */
  private fun calls(): Long = (PerFrameProbeStats.totalCalls - callsBefore).also { callsBefore = PerFrameProbeStats.totalCalls }

  private fun frame(): Long {
    host.pump()
    return calls()
  }

  /** Shows [content] and lets every place send its form. */
  private fun show(content: @Composable () -> Unit) {
    host.setContent { CompositionLocalProvider(LocalHostFeatures provides setOf(KeliverHostFeatures.RECORDED_DRAW_1)) { content() } }
    host.emit()
    rest()
  }

  /** Frames until none runs a lambda; how many did. */
  private fun rest(): Int {
    calls()
    var frames = 0
    var quiet = 0
    while (quiet < 3) {
      check(frames < 200) { "the page does not come to rest" }
      if (frame() > 0) {
        frames++
        quiet = 0
      } else {
        quiet++
      }
    }
    return frames
  }

  private fun last(): String = Json.encodeToString(ListSerializer(Change.serializer()), host.batches.last()).replace("\\\"", "\"")

  private var tick by mutableStateOf(0)

  /** A list made anew each time its caller runs: Compose gives a lambda that captures one a new instance each time, too. */
  @Composable private fun Slid(scale: Float = 100f, more: (Float) -> Float = { 0f }) {
    val x by animateFloatAsState(1f)
    val made = listOf(scale, tick.toFloat())
    Box(Modifier.offset { IntOffset((x * made[0] + more(x)).roundToInt(), 0) })
  }

  @Test fun aNewLambdaInEveryFrameCostsAFewRuns() {
    show {
      val a by animateFloatAsState(0.5f)
      Slid()
      val made = listOf(tick)
      Box(Modifier.graphicsLayer { alpha = a * minOf(1, made.size) })
    }
    val batches = host.batches.size
    repeat(100) {
      tick++
      val runs = frame()
      assertTrue(runs in 1..2 * AT_ONCE, "$runs runs of two lambdas in frame $it")
    }
    assertEquals(batches, host.batches.size, "nothing changed, so nothing is sent")
    val frames = rest()
    assertTrue(frames in 1..10, "the check of the last two went on for $frames frames")
    assertEquals(batches, host.batches.size)
    assertEquals(emptyList(), reports)
  }

  /** A layer that is made anew in each frame and gives the same: the block's own runs are all that is left of the work. */
  @Test fun aNewLambdaThatGivesTheSameIsNotProbedAnew() {
    show {
      val a by animateFloatAsState(0.5f)
      Slid()
      val made = listOf(tick)
      Box(Modifier.graphicsLayer { alpha = a * minOf(1, made.size) })
      Box(Modifier.graphicsLayer { clip = made.isNotEmpty() })
    }
    // A place's second lambda is the first it keeps by the place.
    tick++
    frame()
    val probes = PerFrameProbeStats.runs
    repeat(50) {
      tick++
      frame()
    }
    assertEquals(probes, PerFrameProbeStats.runs)
  }

  @Test fun aSetterTheHostDoesNotMoveIsSentWhenANewBlockChangesIt() {
    show {
      val a by animateFloatAsState(0.5f)
      val made = listOf(tick)
      Box(
        Modifier.graphicsLayer {
          alpha = a
          shadowElevation = (made[0] / 10).toFloat()
        },
      )
    }
    var sent = 0
    repeat(30) {
      tick++
      val batches = host.batches.size
      host.pump()
      if (host.batches.size > batches) sent++
      assertEquals(tick % 10 == 0, host.batches.size > batches, "in frame $tick")
    }
    assertEquals(3, sent)
  }

  @Test fun guestStateThatChangesLaterMeetsTheNewestLambda() {
    var on by mutableStateOf(false)
    show {
      val a by animateFloatAsState(0.5f)
      val made = listOf(tick)
      Box(Modifier.graphicsLayer { translationX = a * (if (on) 1000f + made[0] else 1f) })
      Box(Modifier.offset { IntOffset((a * (if (on) 2000f + made[0] else 1f)).roundToInt(), 0) })
    }
    repeat(5) {
      tick++
      host.pump()
    }
    on = true
    host.pump()
    assertTrue("1005" in last() && "2005" in last(), last())
  }

  @Test fun aNewLambdaThatReadsAnotherStateIsFollowed() {
    val states = List(6) { mutableStateOf(1f) }
    show {
      val a by animateFloatAsState(0.5f)
      val state = states[tick]
      Box(Modifier.graphicsLayer { translationX = a * state.value })
      Box(Modifier.offset { IntOffset((a * state.value).roundToInt(), 0) })
      // No host value: a constant, which has nothing but its run at rest.
      Box(Modifier.graphicsLayer { scaleX = state.value * 2f })
      // Not read at rest.
      Box(Modifier.graphicsLayer { translationX = a + if (a > 3000f) (a - 3000f) * (state.value * 3f - 3f) else 0f })
    }
    repeat(5) {
      tick++
      host.pump()
    }
    states[5].value = 777f
    host.pump()
    assertTrue(Regex("777").findAll(last()).count() >= 2, last())
    assertTrue("1554" in last(), last())
    assertTrue("2329" in last(), last())
  }

  @Test fun aSecondDifferenceAtTheSamePlaceIsFoundToo() {
    var hills by mutableStateOf(listOf<Float>())
    show {
      val x by animateFloatAsState(1f)
      val made = hills
      Box(Modifier.graphicsLayer { translationX = x + made.sumOf { maxOf(0f, 40f - abs(x - it)).toDouble() }.toFloat() })
    }
    // The first hill is a form (three corners); with the second one there are too many. Neither is where a point tells.
    hills = listOf(250f)
    rest()
    assertTrue("250" in last(), last())
    assertEquals(emptyList(), reports)
    hills = listOf(250f, 1024f)
    rest()
    assertEquals(1, reports.size, "$reports")
  }

  @Test fun noFrameSpendsMoreThanItsShareOnTheRestOfTheChecks() {
    show { for (i in 1..9) Slid(scale = 100f * i) }
    tick++
    assertTrue(frame() <= 9 * AT_ONCE)
    var most = 0L
    var all = 0L
    repeat(60) {
      val runs = frame()
      most = maxOf(most, runs)
      all += runs
    }
    assertTrue(most <= 70, "$most runs in one frame")
    assertTrue(all > 9 * 200, "every point is asked in the end: $all")
  }

  @Test fun aFactorThatChangesALittleIsSentAtOnce() {
    var scale by mutableStateOf(100f)
    show { Slid(scale) }
    scale = 100.001f
    host.pump()
    assertTrue("100.001" in last(), last())
  }

  @Test fun aCornerThatMovesIsSentAtOnce() {
    var limit by mutableStateOf(50f)
    show {
      val x by animateFloatAsState(1f)
      val made = listOf(limit)
      Box(Modifier.graphicsLayer { translationX = (x * 100f).coerceIn(-10f, made[0]) })
    }
    for (next in listOf(51f, 49f, 5000f)) {
      limit = next
      val batches = host.batches.size
      host.pump()
      assertTrue(host.batches.size > batches, "a limit of $next is sent in its frame")
      assertTrue("$next" in last() || "${next.toInt()}" in last(), last())
    }
  }

  @Test fun aCornerThatMovesBetweenTwoLinesThatStayIsSentAtOnce() {
    var step by mutableStateOf(5f)
    show {
      val x by animateFloatAsState(1f)
      val made = listOf(step)
      // Level for a while, from `step` on: only there does another step show.
      Box(Modifier.graphicsLayer { translationX = minOf(x, maxOf(made[0], x - 1f)) })
    }
    step = 6f
    val batches = host.batches.size
    host.pump()
    assertTrue(host.batches.size > batches, "sent in its frame")
    assertTrue("[[1,0],[6],[1,-1]]" in last(), last())
  }

  @Test fun aLambdaThatDiffersAtOneFarPointIsFoundWhenThePageRests() {
    var far by mutableStateOf(false)
    show {
      val band = far
      Slid { x -> if (band && x > 200f && x < 300f) 5000f else 0f }
    }
    far = true
    frame()
    assertEquals(emptyList(), reports)
    val frames = rest()
    assertTrue(frames <= 10, "$frames frames")
    assertEquals(1, reports.size, reports.toString())
    assertTrue("at input 256.0 it gives 30600" in reports[0], reports[0])
  }

  @Test fun aLambdaThatDiffersAtOneFarPointIsFoundWhileThePageChangesInEveryFrame() {
    var far by mutableStateOf(false)
    show {
      val band = far
      Slid { x -> if (band && x > 200f && x < 300f) 5000f else 0f }
    }
    far = true
    var frames = 0
    while (reports.isEmpty() && frames < 150) {
      tick++
      host.pump()
      frames++
    }
    assertEquals(1, reports.size, "after $frames frames")
  }

  @Test fun aNewTargetCostsAFewRuns() {
    var target by mutableStateOf(0f)
    show {
      val x by animateFloatAsState(target)
      Box(Modifier.offset { IntOffset((x * 100f).roundToInt(), 0) })
      Box(
        Modifier.graphicsLayer {
          alpha = x
          scaleX = 1f - x * 0.1f
        },
      )
    }
    for (next in listOf(1f, 0f, 0.5f)) {
      target = next
      val runs = frame()
      assertTrue(runs in 1..2 * AT_ONCE, "$runs runs for the target $next")
      assertEquals(0, rest())
    }
  }

  @Test fun aNewTargetFindsAPlainVariableThatChanged() {
    var target by mutableStateOf(0f)
    val plain = floatArrayOf(100f)
    show {
      val x by animateFloatAsState(target)
      Box(Modifier.offset { IntOffset((x * plain[0]).roundToInt(), 0) })
    }
    plain[0] = 300f
    target = 1f
    host.pump()
    assertTrue(""""lines":[[300,""" in last(), last())
  }

  @Test fun guestStateThatOnlyALaterCheckReadsIsFollowed() {
    var bump by mutableStateOf(0f)
    show { Slid { x -> if (x > 3000f && x < 5000f) bump else 0f } }
    // The first lambda was recognised in full; this one takes its form, and reads `bump` in a later frame only.
    tick++
    rest()
    assertEquals(emptyList(), reports)
    bump = 100000f
    rest()
    assertEquals(1, reports.size, "a lambda that has a jump now")
  }

  private companion object {
    /** The most runs of one lambda in the frame that brings it: at rest, the points that tell, and two of the others. */
    const val AT_ONCE = 14L
  }
}
