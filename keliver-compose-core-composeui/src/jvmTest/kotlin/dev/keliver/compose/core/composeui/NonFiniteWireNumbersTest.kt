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

import androidx.compose.animation.core.AnimationVector2D
import androidx.compose.animation.core.KeyframesSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import dev.keliver.compose.animation.core.AnimationSpecWire
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json

/**
 * Numbers a faulty or taken-over guest can put on the wire that its own types never send (`NaN`, `"Infinity"`, `1e999`, a size
 * past what a layout holds): the host's decoders use their fallback, and nothing reaches a `roundToInt()` in layout or drawing.
 */
class NonFiniteWireNumbersTest {
  private fun quietly(block: () -> Unit) {
    val sink = GeneratedMismatches.sink
    GeneratedMismatches.sink = {}
    try {
      block()
    } finally {
      GeneratedMismatches.sink = sink
      GeneratedMismatches.reset()
    }
  }

  private fun wire(json: String) = AnimationSpecWire(Json.parseToJsonElement(json))

  @Test fun aKeyframeThatIsNotFiniteMakesTheSpecATween() = quietly {
    for (value in listOf("1e999", "-1e999", "\"NaN\"", "\"Infinity\"", "1e39")) {
      val spec = wire("""{"keyframes":[300,0,[[0,100,$value]]]}""").toAnimationSpec<Float>()
      assertTrue(spec is TweenSpec<*>, "$value: $spec")
    }
    assertTrue(wire("""{"keyframes":[300,0,[[0,100,5]]]}""").toAnimationSpec<Float>() is KeyframesSpec<*>)
    // A fraction that is not finite is refused the same way.
    assertTrue(wire("""{"keyframes":[300,0,[[1,"NaN",5]]]}""").toAnimationSpec<Float>() is TweenSpec<*>)
  }

  @Test fun aSpringComposeWouldRefuseWhenItStartsIsATween() = quietly {
    for (args in listOf("[-1,200]", "[1,0]", "[1,-5]", "[\"NaN\",200]", "[1,1e999]")) {
      assertTrue(wire("""{"spring":$args}""").toAnimationSpec<Float>() is TweenSpec<*>, args)
    }
    assertTrue(wire("""{"spring":[0,200]}""").toAnimationSpec<Float>() is SpringSpec<*>)
    assertTrue(wire("""{"spring":[1,1500]}""").toAnimationSpec<Float>() is SpringSpec<*>)
  }

  @Test fun anAnimatedSizeIsKeptWithinWhatALayoutHolds() = quietly {
    assertEquals(IntSize(1_080, 2_400), fittedSize(1_080, 2_400))
    assertEquals(IntSize(0, 0), fittedSize(-5, -5))
    for ((w, h) in listOf(2_000_000_000 to 2_000_000_000, Int.MAX_VALUE to 1, 1 to Int.MAX_VALUE, 100_000 to 100_000)) {
      val size = fittedSize(w, h)
      Constraints.fixed(size.width, size.height) // Throws for a size Constraints cannot hold.
    }
    // A keyframe of an IntSize spec is read through the same limit.
    val spec = wire("""{"keyframes":[300,0,[[0,100,[2000000000,2000000000]]]]}""").toCompose<IntSize>()
    val vectorized = spec.vectorize(IntSize.VectorConverter)
    val zero = AnimationVector2D(0f, 0f)
    for (frame in 0L..20L) {
      val v = vectorized.getValueFromNanos(frame * 16_000_000L, zero, AnimationVector2D(100f, 100f), zero)
      Constraints.fixed(v.v1.toInt(), v.v2.toInt())
    }
  }

  @Test fun anEasingThatOvershootsCannotTakeASizePastTheLimit() = quietly {
    val spec = fittedSizeSpec(tween(durationMillis = 100, easing = { 1_000f }))
    val vectorized = spec.vectorize(IntSize.VectorConverter)
    val zero = AnimationVector2D(0f, 0f)
    val target = AnimationVector2D(200_000f, 200_000f)
    for (frame in 1L..5L) {
      val v = vectorized.getValueFromNanos(frame * 16_000_000L, zero, target, zero)
      assertTrue(!v.v1.isNaN() && !v.v2.isNaN(), "$v")
      Constraints.fixed(v.v1.toInt(), v.v2.toInt())
    }
    // An honest frame is the inner spec's own.
    val honest = fittedSizeSpec(tween(durationMillis = 100)).vectorize(IntSize.VectorConverter)
    val inner = tween<IntSize>(durationMillis = 100).vectorize(IntSize.VectorConverter)
    val end = AnimationVector2D(1_080f, 2_400f)
    for (frame in 0L..7L) {
      val t = frame * 16_000_000L
      assertEquals(inner.getValueFromNanos(t, zero, end, zero).toString(), honest.getValueFromNanos(t, zero, end, zero).toString())
    }
    // A spring is kept as it is, so a transition keeps it when it is interrupted.
    val springSpec = spring<IntSize>()
    assertSame(springSpec, fittedSizeSpec(springSpec))
  }

  @Test fun aRangeThatIsNotFiniteIsTheWholeRange() = quietly {
    assertEquals(0f..1f, (Float.NaN..1f).keptWithin(0f..1f))
    assertEquals(0f..10f, (0f..Float.POSITIVE_INFINITY).keptWithin(0f..10f))
    assertEquals(0f..1f, (0f..1f).keptWithin(0f..Float.NaN))
    assertEquals(2f..3f, (2f..3f).keptWithin(0f..10f))
  }
}
