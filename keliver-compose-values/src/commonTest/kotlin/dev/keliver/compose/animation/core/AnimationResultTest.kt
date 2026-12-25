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
@file:OptIn(KeliverGuestClockedAnimation::class)

package dev.keliver.compose.animation.core

import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.State
import kotlin.coroutines.Continuation
import kotlin.coroutines.startCoroutine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** `animateTo` returns Compose's `AnimationResult`: `endState` and `endReason`. The frames are the test's, 16 ms apart. */
class AnimationResultTest {
  private class StepClock : MonotonicFrameClock {
    private var now = 0L

    override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R {
      now += 16_000_000L
      return onFrame(now)
    }
  }

  /** The clock never suspends, so the block has finished when this returns. */
  private fun <T> onSteps(block: suspend () -> T): T {
    var result: Result<T>? = null
    block.startCoroutine(Continuation(StepClock()) { result = it })
    return result!!.getOrThrow()
  }

  @Test fun theResultHasTheEndStateAsComposeNamesIt() {
    val animatable = Animatable(0f)
    val result = onSteps { animatable.animateTo(10f, tween(durationMillis = 32)) }
    val end: AnimationState<Float, AnimationVector1D> = result.endState
    assertEquals(AnimationEndReason.Finished, result.endReason)
    assertEquals(10f, end.value)
    assertEquals(0f, end.velocity)
    assertEquals(0f, end.velocityVector.value)
    assertFalse(end.isRunning)
    // Frames at 16, 32 and 48 ms: the animation starts on the first and has run its 32 ms on the third.
    assertEquals(48_000_000L, end.lastFrameTimeNanos)
    assertEquals(48_000_000L, end.finishedTimeNanos)
  }

  /** Compose's `AnimationState` is a `State`, and it does not follow the `Animatable` after the animation. */
  @Test fun theEndStateIsAStateThatStaysWhereTheAnimationEnded() {
    val animatable = Animatable(0f)
    val end: State<Float> = onSteps {
      val first = animatable.animateTo(10f, snap())
      animatable.animateTo(20f, snap())
      first.endState
    }
    assertEquals(10f, end.value)
    assertEquals(20f, animatable.value)
  }
}
