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
@file:OptIn(RedwoodCodegenApi::class, KeliverGeneratedApi::class, ExperimentalKeliverHostFeaturesApi::class, ExperimentalKeliverBackApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.EventDelivery
import dev.keliver.compose.ExperimentalKeliverBackApi
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.KeliverScreenPresence
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.LocalKeliverScreenPresence
import dev.keliver.compose.animation.core.AnimationMismatches
import dev.keliver.compose.animation.core.animateFloatAsState
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.offset
import dev.keliver.compose.material3.LinearProgressIndicator
import dev.keliver.compose.perframe.PerFrameProbeStats
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.graphicsLayer
import dev.keliver.compose.ui.unit.IntOffset
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.protocol.Change
import kotlin.math.roundToInt
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * Design §37.6: in a release build the first frame of a screen sends its per-frame lambdas at rest, and the probes run in the
 * frames after it, one lambda each. The real guest runtime and protocol; what is read is what travelled, and the lambda calls.
 */
class PerFrameFirstFrameTest {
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

  private fun show(features: Set<String> = setOf(KeliverHostFeatures.RECORDED_DRAW_1), content: @Composable () -> Unit) {
    calls()
    host.setContent { CompositionLocalProvider(LocalHostFeatures provides features) { content() } }
    host.emit()
  }

  private fun wire(batch: List<Change>): String = Json.encodeToString(ListSerializer(Change.serializer()), batch).replace("\\\"", "\"")

  private fun last(): String = wire(host.batches.last())

  /** One frame; the lambda calls it made. */
  private fun frame(): Long {
    host.pump()
    return calls()
  }

  @Composable private fun Moving(target: Float = 1f, scale: Float = 100f) {
    val x by animateFloatAsState(target)
    Box(Modifier.offset { IntOffset((x * scale).roundToInt(), 0) })
  }

  @Test fun theFirstFrameHasTheOffsetAtRestAndTheNextOneItsForm() {
    show { Moving() }
    val atOpen = calls()
    assertTrue(atOpen <= REST, "$atOpen calls before the first frame")
    // Drawn at the value at rest, with the animation the host must run from now on.
    assertTrue(""""out":[{"k":100""" in last(), last())
    assertTrue(""""in":""" in last(), last())
    val probed = frame()
    assertTrue(probed > PROBE, "$probed calls in the next frame")
    assertFalse(""""out":[{"k":100""" in last(), last())
    val batches = host.batches.size
    repeat(5) { assertEquals(0, frame(), "probed once") }
    assertEquals(batches, host.batches.size)
  }

  @Test fun aLayerAndAProgressWaitTheSameWay() {
    show {
      val a by animateFloatAsState(0.5f)
      Box(
        Modifier.graphicsLayer {
          alpha = a
          rotationZ = a * 40f
        },
      )
      LinearProgressIndicator(progress = { a * 0.5f })
    }
    val atOpen = calls()
    assertTrue(atOpen <= 2 * REST, "$atOpen calls before the first frame")
    val first = last()
    assertTrue(""""k":0.25""" in first, first)
    assertTrue(frame() > PROBE)
    assertTrue(frame() > PROBE)
    assertEquals(0, frame())
    // A layer's probe is read through two derived states: a second probe of it would be answered from the remembered forms.
    assertEquals(0, PerFrameProbeStats.memoHits, "each lambda is probed once")
  }

  @Test fun onePlaceIsProbedPerFrameInTheOrderTheyWereComposed() {
    // Different factors: a form that is known already costs less than a first probe.
    show { for (i in 1..4) Moving(scale = i * 100f) }
    assertTrue(calls() <= 4 * REST)
    val ids = mutableListOf<Int>()
    repeat(4) {
      assertTrue(frame() > PROBE)
      ids += host.batches.last().map { it.id.value }.distinct().single()
    }
    assertEquals(ids.sorted(), ids)
    assertEquals(4, ids.distinct().size)
    assertEquals(0, frame())
  }

  @Test fun aPlaceThatLeavesBeforeItsTurnIsNeverProbed() {
    var shown by mutableStateOf(true)
    show {
      Moving(scale = 100f)
      if (shown) Moving(scale = 200f)
      Moving(scale = 300f)
    }
    assertTrue(frame() > PROBE)
    val runs = PerFrameProbeStats.runs
    shown = false
    repeat(4) { frame() }
    assertEquals(1, PerFrameProbeStats.runs - runs, "the third place only")
  }

  @Test fun aNewTargetBeforeTheTurnIsProbedWithTheTarget() {
    var target by mutableStateOf(0f)
    show {
      Moving(scale = 100f)
      Moving(target, scale = 200f)
    }
    calls()
    target = 1f
    frame()
    // The batch that starts the movement has the complete form: the host never moves a constant.
    val moved = host.batches.last().groupBy { it.id.value }
    val second = wire(moved.getValue(moved.keys.max()))
    assertFalse(""""out":[{"k":""" in second, second)
    val batches = host.batches.size
    repeat(4) { frame() }
    assertEquals(batches, host.batches.size, "nothing is left to send")
  }

  @Test fun aFingerHasTheFrameAndAWaitingProbeRunsWhenItRests() {
    show { Moving() }
    calls()
    repeat(5) {
      EventDelivery.touches++
      assertEquals(0, frame(), "frame $it belongs to the finger")
    }
    assertTrue(frame() > PROBE)
  }

  @Test fun aFingerThatNeverRestsDelaysAProbeThirtyFramesAtMost() {
    show { Moving() }
    calls()
    var waited = 0
    while (waited < 100) {
      EventDelivery.touches++
      if (frame() > 0) break
      waited++
    }
    assertEquals(30, waited)
  }

  @Test fun aPreparedScreenIsProbedWhileItIsPrepared() {
    val unseen = object : KeliverScreenPresence {
      override val isSeen = false
      override val visit = 0
      override val isGone = false
    }
    show { CompositionLocalProvider(LocalKeliverScreenPresence provides unseen) { Moving() } }
    assertTrue(calls() > PROBE)
    assertEquals(0, frame())
  }

  @Test fun aLambdaTheHostCannotEvaluateIsStillReportedInAReleaseBuild() {
    show {
      val a by animateFloatAsState(0.5f)
      LinearProgressIndicator(progress = { a * a })
    }
    assertEquals(emptyList(), reports)
    assertTrue(""""k":0.25""" in last(), last())
    frame()
    assertEquals(1, reports.count { "Drawn at its value at rest" in it }, reports.toString())
    assertEquals(1, reports.size)
  }

  @Test fun aDebugBuildRefusesAtTheComposition() {
    assertFailsWith<Throwable> {
      show(setOf(KeliverHostFeatures.ANIMATION_AUDIT_1)) {
        val a by animateFloatAsState(0.5f)
        LinearProgressIndicator(progress = { a * a })
      }
    }.also { assertTrue("is not a form the host can evaluate" in it.message.orEmpty(), "$it") }
  }

  @Test fun aDebugBuildProbesAtTheComposition() {
    show(setOf(KeliverHostFeatures.ANIMATION_AUDIT_1)) { Moving() }
    assertTrue(calls() > PROBE)
  }

  @Test fun aSecondInstanceAtAPlaceIsNotSentAtRest() {
    var scale by mutableStateOf(100f)
    show { Moving(scale = scale) }
    assertTrue(frame() > PROBE)
    scale = 300f
    frame()
    assertFalse(""""out":[{"k":""" in last(), last())
  }

  private companion object {
    /** The most calls a lambda at rest may cost: its one run, and the fallback. */
    const val REST = 3L

    /** Fewer than any probe makes. */
    const val PROBE = 50L
  }
}
