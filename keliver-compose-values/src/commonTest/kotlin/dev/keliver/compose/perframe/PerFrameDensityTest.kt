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
@file:OptIn(KeliverGeneratedApi::class, RedwoodCodegenApi::class)

package dev.keliver.compose.perframe

import androidx.compose.runtime.snapshots.Snapshot
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.animation.core.AnimatedRef
import dev.keliver.compose.animation.core.AnimationMismatches
import dev.keliver.compose.animation.core.FloatReadHandle
import dev.keliver.compose.animation.core.LoggedState
import dev.keliver.compose.hostDensity
import dev.keliver.compose.ui.unit.Dp
import dev.keliver.compose.ui.unit.IntOffset
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlin.math.roundToInt
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * MS4-51b slice 2b (design §37.2): `Density`'s members inside `Modifier.offset { … }`. The probe runs at the host's density
 * (`UiConfiguration.density`, kept as snapshot state), so `8.dp.roundToPx()` is a constant of the form; a change of density
 * probes the lambda again.
 */
class PerFrameDensityTest {
  @BeforeTest fun setUp() {
    PerFrameProbes.strictOverride = true
    PerFrameCache.clear()
    PerFrameBudget.reset()
  }

  @AfterTest fun tearDown() {
    PerFrameProbes.strictOverride = null
    PerFrameProbes.pending.clear()
    AnimationMismatches.reset()
    Snapshot.withMutableSnapshot { hostDensity = 1f }
  }

  private fun anim(target: Float): LoggedState<Float> {
    val h = FloatReadHandle()
    h.ref = AnimatedRef(h.id, null)
    return LoggedState(target, h)
  }

  private fun density(value: Float) = Snapshot.withMutableSnapshot { hostDensity = value }

  @Test fun dpConversionsAreConstantsAtTheHostsDensity() {
    density(2.625f)
    val a = anim(1f)
    val form = perFrameIntOffset("Modifier.offset { … }") {
      IntOffset(8.dp.roundToPx() + (a.value * 100f).roundToInt(), 4.dp.toPx().roundToInt())
    }.compile()
    // 8 dp = 21 px; 4 dp = 10.5 px, which rounds up as Compose's roundToPx does.
    assertEquals(IntOffset(21 + 40, 11), IntOffset(form.evalInt(0, 0.4f), form.evalInt(1, 0.4f)))
    assertEquals(IntOffset(21 + 100, 11), IntOffset(form.evalInt(0, 1f), form.evalInt(1, 1f)))
    assertEquals(IntOffset(21, 11), IntOffset(form.evalInt(0, 0f), form.evalInt(1, 0f)))
  }

  @Test fun pixelsBackToDpAndInfinity() {
    density(2f)
    val a = anim(1f)
    val form = perFrameIntOffset("Modifier.offset { … }") {
      IntOffset((a.value * 10f).roundToInt(), 30.toDp().value.roundToInt() + 7.5f.toDp().value.roundToInt())
    }.compile()
    // 30 px = 15 dp, 7.5 px = 3.75 dp -> 4.
    assertEquals(19, form.evalInt(1, 0.5f))
    assertEquals(
      Int.MAX_VALUE,
      with(object : dev.keliver.compose.ui.unit.Density {
        override val density: Float = 2f
        override val fontScale: Float = 1f
      }) { Dp.Infinity.roundToPx() },
    )
  }

  /** Review of #471, item 6: `Dp.Unspecified.roundToPx()` is 0 as Compose gives it, not an exception. */
  @Test fun anUnspecifiedDpRoundsToZeroPixels() {
    with(object : dev.keliver.compose.ui.unit.Density {
      override val density: Float = 2.625f
      override val fontScale: Float = 1f
    }) {
      assertEquals(0, Dp.Unspecified.roundToPx())
      assertEquals(Int.MAX_VALUE, Dp.Infinity.roundToPx())
    }
  }

  @Test fun aChangeOfDensityProbesTheLambdaAgain() {
    density(1f)
    val a = anim(1f)
    val lambda: dev.keliver.compose.ui.unit.Density.() -> IntOffset = { IntOffset(10.dp.roundToPx() + (a.value * 10f).roundToInt(), 0) }
    val one = perFrameIntOffset("Modifier.offset { … }", lambda).compile()
    assertEquals(10, one.evalInt(0, 0f))
    density(3f)
    val three = perFrameIntOffset("Modifier.offset { … }", lambda).compile()
    assertEquals(30, three.evalInt(0, 0f))
    assertEquals(40, three.evalInt(0, 1f))
  }
}
