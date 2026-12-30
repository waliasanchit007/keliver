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
@file:OptIn(ExperimentalKeliverHostFeaturesApi::class, ExperimentalCoroutinesApi::class, KeliverGeneratedApi::class)

package dev.keliver.compose.ui.draw

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.animation.core.AnimationMismatches
import dev.keliver.compose.animation.core.LinearEasing
import dev.keliver.compose.animation.core.animateDpAsState
import dev.keliver.compose.animation.core.animateFloat
import dev.keliver.compose.animation.core.animateFloatAsState
import dev.keliver.compose.animation.core.infiniteRepeatable
import dev.keliver.compose.animation.core.rememberInfiniteTransition
import dev.keliver.compose.animation.core.tween
import dev.keliver.compose.core.compose.ExtraDrawBehindImpl
import dev.keliver.compose.core.compose.ExtraDrawWithContentImpl
import dev.keliver.compose.internal.rememberModifierEvents
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/**
 * docs/MOVING_DRAWINGS.md, "The message": a drawing recorded for a host that cannot move it says so in a debug build, once, with
 * the place, the value and what to do. What is sent does not change.
 */
class MovingDrawingMessageTest {
  private class NoNodes : AbstractApplier<Unit>(Unit) {
    override fun insertTopDown(index: Int, instance: Unit) = Unit
    override fun insertBottomUp(index: Int, instance: Unit) = Unit
    override fun remove(index: Int, count: Int) = Unit
    override fun move(from: Int, to: Int, count: Int) = Unit
    override fun onClear() = Unit
  }

  private val reports = mutableListOf<String>()
  private val sink = AnimationMismatches.sink

  @BeforeTest fun listen() {
    AnimationMismatches.reset()
    AnimationMismatches.sink = { reports += it }
  }

  @AfterTest fun restore() {
    AnimationMismatches.sink = sink
    AnimationMismatches.reset()
  }

  private var sent = ""

  /** Composes one widget with [modifier] on a host with [features], then again after [change]. */
  private fun TestScope.guest(features: Set<String>, change: () -> Unit = {}, modifier: @Composable () -> Modifier) {
    val clock = BroadcastFrameClock()
    val recomposer = Recomposer(coroutineContext + clock)
    val composition = Composition(NoNodes(), recomposer)
    var frame = 0L
    backgroundScope.launch(clock) { recomposer.runRecomposeAndApplyChanges() }

    fun settle() = repeat(4) {
      Snapshot.sendApplyNotifications()
      runCurrent()
      frame += 16_000_000L
      clock.sendFrame(frame)
      runCurrent()
    }
    composition.setContent {
      CompositionLocalProvider(LocalHostFeatures provides features) {
        rememberModifierEvents(modifier()).modifier.forEach {
          if (it is ExtraDrawBehindImpl) sent = it.block
          if (it is ExtraDrawWithContentImpl) sent = it.block
        }
      }
    }
    settle()
    change()
    settle()
    composition.dispose()
    recomposer.cancel()
  }

  private val release = setOf(KeliverHostFeatures.RECORDED_DRAW_1)
  private val debug = release + KeliverHostFeatures.ANIMATION_AUDIT_1

  @Composable
  private fun gauge(target: Float): Modifier {
    val sweep by animateFloatAsState(target, label = "sweep")
    return Modifier.drawBehindAt("Canvas { … }") { drawArc(Color.Red, 0f, sweep, false) }
  }

  @Test fun aMovingValueReadInADrawingIsReportedOnceWithThePlaceAndWhatToDo() = runTest {
    val target = mutableStateOf(90f)
    guest(debug, change = { target.value = 180f }) { gauge(target.value) }
    assertEquals(1, reports.size, "$reports")
    val said = reports.single()
    assertTrue("`Canvas { … }` reads the animated value 'sweep' (animateFloatAsState)" in said, said)
    assertTrue("jumps to the target" in said && "graphicsLayer" in said && "Animatable" in said, said)
    assertTrue("180" in sent, "the drawing is at its target, as before: $sent")
  }

  @Test fun eachValueIsNamedAndAnInfiniteOneByItsCall() = runTest {
    guest(debug) {
      val width by animateDpAsState(4.dp)
      val turn by rememberInfiniteTransition().animateFloat(0f, 360f, infiniteRepeatable(tween(1000, easing = LinearEasing)), label = "turn")
      Modifier.drawWithContent {
        drawContent()
        drawArc(Color.Red, turn, width.value, false)
      }
    }
    assertEquals(2, reports.size, "$reports")
    assertTrue(reports.all { "`Modifier.drawWithContent { … }`" in it }, "$reports")
    assertTrue(reports.any { "'turn' (rememberInfiniteTransition().animateFloat)" in it }, "$reports")
    assertTrue(reports.any { "animateDpAsState" in it && "give it a `label`" in it }, "$reports")
  }

  @Test fun aReleaseHostAndAStillDrawingSayNothing() = runTest {
    guest(release) { gauge(90f) }
    val still = mutableStateOf(90f)
    guest(debug, change = { still.value = 10f }) { Modifier.drawBehind { drawArc(Color.Red, 0f, still.value, false) } }
    assertEquals(emptyList(), reports.toList())
  }
}
