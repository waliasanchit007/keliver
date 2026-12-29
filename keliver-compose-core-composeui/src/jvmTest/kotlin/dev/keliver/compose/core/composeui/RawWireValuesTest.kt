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

import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.VectorConverter
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.TextRange
import dev.keliver.compose.animation.core.AnimationSpecWire
import dev.keliver.compose.wire.ImeActionCode
import dev.keliver.compose.wire.KeyboardActionsWire
import dev.keliver.compose.wire.TextFieldValueWire
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertTrue
import kotlin.time.measureTime
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int

/**
 * Values a faulty or taken-over guest can put on the wire, which its own API would refuse (so [OutOfRangeValuesTest], which goes
 * through that API, cannot send them): the host's decoder keeps them in range or leaves them out, and never throws.
 */
@OptIn(ExperimentalTestApi::class)
class RawWireValuesTest {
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

  @Test fun aTextFieldValueOutsideItsTextIsKeptInside() = quietly {
    val thrown = mutableListOf<String>()
    for (wire in listOf(
      TextFieldValueWire("a", -1, 0, -1, -1),
      TextFieldValueWire("a", 0, -5),
      TextFieldValueWire("a", Int.MIN_VALUE, Int.MAX_VALUE),
      TextFieldValueWire("abc", 1, 2, 0, -7),
      TextFieldValueWire("abc", 1, 2, 2, 99),
    )) {
      try {
        val value = wire.toCompose()
        assertTrue(value.selection.min >= 0 && value.selection.max <= wire.text.length, "$wire")
      } catch (e: Throwable) {
        thrown += "$wire: ${e::class.simpleName}: ${e.message?.take(100)}"
      }
    }
    assertTrue(thrown.isEmpty(), thrown.joinToString("\n"))
  }

  @Test fun anAnchoredDraggableInitThatIsNotANumberIsItsDefault() = quietly {
    assertEquals(0, initInt(JsonPrimitive("x"), 0))
    assertEquals(-1, initInt(JsonPrimitive(1e30), -1))
    assertEquals(-1, initInt(JsonPrimitive(1.5), -1))
    assertEquals(-1, initInt(JsonObject(emptyMap()), -1))
    assertEquals(-1, initInt(Json.parseToJsonElement("[1]"), -1))
    assertEquals(7, initInt(JsonPrimitive(7), 0))
  }

  @Test fun anchorsThatCannotBeReadAreLeftOut() = quietly {
    val anchors = hostAnchors(Json.parseToJsonElement("""[[1, 10.0], ["x", 2], [2], 3, [3, "NaN"], [4, "Infinity"], [5, 1e39], [6, 20]]"""))
    assertEquals(2, anchors.size)
    assertEquals(10f, anchors.positionOf(1))
    assertEquals(20f, anchors.positionOf(6))
    assertEquals(0, hostAnchors(JsonPrimitive("x")).size)
  }

  @Test fun anEasingOutOfRangeRunsItsFrames() = quietly {
    val thrown = mutableListOf<String>()
    for (easing in listOf("[1e38,0,2,1]", "[0.5,1e38,0.5,-1e38]", "[-3,0,4,1]", "[0,0,1]", "[\"NaN\",0,1,1]", "[0.4,0,0.2,1]")) {
      try {
        val wire = AnimationSpecWire(Json.parseToJsonElement("""{"tween":[100,0,$easing]}"""))
        val spec = composeSpec<Float>(wire) { null }.vectorize(Float.VectorConverter)
        val zero = AnimationVector1D(0f)
        for (frame in 0L..7L) {
          val value = spec.getValueFromNanos(frame * 16_000_000L, zero, AnimationVector1D(1f), zero).value
          assertTrue(value.isFinite() && kotlin.math.abs(value) <= 1_000f, "$easing at frame $frame: $value")
        }
      } catch (e: Throwable) {
        thrown += "$easing: ${e::class.simpleName}: ${e.message?.take(100)}"
      }
    }
    assertTrue(thrown.isEmpty(), thrown.joinToString("\n"))
  }

  /** Each value above is one Compose itself throws on, where nothing in the host would catch it: what the decoders guard against. */
  @Test fun composeThrowsOnTheRawValues() {
    assertFails { TextRange(-1, 0) }
    assertFails {
      androidx.compose.material3.TopAppBarState(-Float.MAX_VALUE, 0f, 0f).apply {
        heightOffsetLimit = 50f
        heightOffset = -10f
      }
    }
    assertFails { androidx.compose.animation.core.CubicBezierEasing(Float.NaN, 0f, 1f, 1f) }
    // A huge y eases to a huge value: an animated size or offset of 1e37 overflows layout's constraints.
    assertTrue(androidx.compose.animation.core.CubicBezierEasing(0.5f, 1e38f, 0.5f, 1e38f).transform(0.5f) > 1e30f)
    assertFails { JsonPrimitive("x").int }
  }

  @Test fun anHonestXOutsideZeroToOneAnimatesAsInCompose() = quietly {
    for (points in listOf(listOf(-0.2f, 0f, 1.2f, 1f), listOf(1.5f, 0.2f, -0.5f, 0.8f), listOf(-3f, 0f, 4f, 1f))) {
      val ours = easingOf(points)
      val compose = androidx.compose.animation.core.CubicBezierEasing(points[0], points[1], points[2], points[3])
      for (i in 0..1_000) assertEquals(compose.transform(i / 1_000f), ours.transform(i / 1_000f), "$points at ${i / 1_000f}")
    }
  }

  /** Compose 1.12 throws "has no solution" at some fractions for these (measured); each such frame is linear, the rest as Compose. */
  @Test fun aCurveComposeCannotEvaluateEverywhereIsComposesWhereItCan() = quietly {
    for (points in listOf(listOf(100f, 0f, 100f, 1f), listOf(-9.75f, 0f, -9.5f, 1f), listOf(1e38f, 0f, 1e38f, 1f))) {
      val ours = easingOf(points)
      val compose = androidx.compose.animation.core.CubicBezierEasing(points[0], points[1], points[2], points[3])
      var composeThrew = 0
      for (i in 1..9_999) {
        val fraction = i / 10_000f
        val expected = try {
          compose.transform(fraction)
        } catch (e: IllegalArgumentException) {
          composeThrew++
          fraction
        }
        assertEquals(expected, ours.transform(fraction), "$points at $fraction")
      }
      assertTrue(composeThrew > 0, "$points: Compose evaluates it everywhere now; the case no longer shows the guard")
    }
  }

  @Test fun aHugeKeyboardRequestCountEndsItsFrameAtOnce() = quietly {
    var runs = 0L
    runComposeUiTest {
      var wire by mutableStateOf(KeyboardActionsWire(handled = 1, defaultRequests = 0, defaultAction = ImeActionCode.DONE))
      val last = LastScope()
      setContent { RunDefaultRequests(wire, last) { runs++ } }
      waitForIdle()
      val took = measureTime {
        wire = KeyboardActionsWire(handled = 1, defaultRequests = Int.MAX_VALUE, defaultAction = ImeActionCode.DONE)
        waitForIdle()
      }
      assertTrue(took.inWholeMilliseconds < 1_000, "took $took")
      assertEquals(MAX_DEFAULT_REQUESTS.toLong(), runs)
    }
  }

  @Test fun anOrdinaryKeyboardRequestCountRunsEachRequest() = quietly {
    var runs = 0
    runComposeUiTest {
      var wire by mutableStateOf(KeyboardActionsWire(handled = 1, defaultRequests = 4, defaultAction = ImeActionCode.DONE))
      val last = LastScope()
      setContent { RunDefaultRequests(wire, last) { runs++ } }
      waitForIdle()
      wire = KeyboardActionsWire(handled = 1, defaultRequests = 7, defaultAction = ImeActionCode.DONE)
      waitForIdle()
      assertEquals(3, runs)
    }
  }

  @Test fun aTopAppBarLimitAboveZeroIsKeptAtZero() = quietly {
    val state = androidx.compose.material3.TopAppBarState(-Float.MAX_VALUE, 0f, 0f)
    runBlocking { TopAppBarStateRemote.invoke(state, 2, JsonObject(mapOf("value" to JsonPrimitive(50f)))) {} }
    // Compose coerces the offset into limit..0, which throws for a limit above 0; nested scroll sets it on every drag.
    state.heightOffset = -10f
    assertEquals(0f, state.heightOffsetLimit)
  }
}
