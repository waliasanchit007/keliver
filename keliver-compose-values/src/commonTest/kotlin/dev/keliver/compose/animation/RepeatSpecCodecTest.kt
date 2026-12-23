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
@file:OptIn(dev.keliver.compose.wire.KeliverGeneratedApi::class)

package dev.keliver.compose.animation

import dev.keliver.compose.animation.core.DecodedSpec
import dev.keliver.compose.animation.core.LinearEasing
import dev.keliver.compose.animation.core.RepeatMode
import dev.keliver.compose.animation.core.StartOffset
import dev.keliver.compose.animation.core.StartOffsetType
import dev.keliver.compose.animation.core.decode
import dev.keliver.compose.animation.core.infiniteRepeatable
import dev.keliver.compose.animation.core.keyframes
import dev.keliver.compose.animation.core.repeatable
import dev.keliver.compose.animation.core.tween
import dev.keliver.compose.animation.core.wire
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.Dp
import dev.keliver.compose.ui.unit.IntOffset
import dev.keliver.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** MS4-20b: keyframes, repeatable and infiniteRepeatable travel as data and decode back to the same parts. */
class RepeatSpecCodecTest {
  @Test fun keyframesTravelWithTheirEntriesAndEasings() {
    val spec = keyframes<Float> {
      durationMillis = 500
      delayMillis = 20
      0f at 0
      0.5f at 100 using LinearEasing
      1f atFraction 1f
    }
    assertEquals("""{"keyframes":[500,20,[[0,0,0],[0,100,0.5,"linear"],[1,1,1]]]}""", spec.wire.toString())
    val d = assertIs<DecodedSpec.Keyframes>(spec.wire.decode())
    assertEquals(500, d.durationMillis)
    assertEquals(20, d.delay)
    assertEquals(listOf(0, 100, null), d.entries.map { it.timestamp })
    assertEquals(listOf(null, null, 1f), d.entries.map { it.fraction })
    assertEquals(listOf(false, true, false), d.entries.map { it.easingSet })
    assertNull(d.entries[1].easing, "linear decodes to a null curve")
  }

  @Test fun keyframeValuesTravelByTheirType() {
    assertEquals("""{"keyframes":[300,0,[[0,0,8]]]}""", keyframes<Dp> { 8.dp at 0 }.wire.toString())
    assertEquals(
      """{"keyframes":[300,0,[[0,0,[1,2]]]]}""",
      keyframes<IntOffset> { IntOffset(1, 2) at 0 }.wire.toString(),
    )
    val c = Color(0xFF6750A4)
    assertEquals(
      """{"keyframes":[300,0,[[0,0,"${c.value}"]]]}""",
      keyframes<Color> { c at 0 }.wire.toString(),
    )
  }

  @Test fun aThemeColourIsNotAKeyframeValue() {
    val e = assertFailsWith<IllegalArgumentException> { keyframes<Color> { Color.reference("colorScheme.primary", 1f) at 0 }.wire }
    assertTrue("theme colour" in e.message!!, e.message)
  }

  @Test fun repeatableAndInfiniteWrapTheirAnimation() {
    val r = repeatable(3, tween<Float>(200, easing = LinearEasing), RepeatMode.Reverse, StartOffset(50, StartOffsetType.FastForward))
    assertEquals("""{"repeat":[3,{"tween":[200,0,"linear"]},1,50,1]}""", r.wire.toString())
    val d = assertIs<DecodedSpec.Repeatable>(r.wire.decode())
    assertEquals(3, d.iterations)
    assertTrue(d.reverse)
    assertTrue(d.fastForward)
    assertEquals(50, d.offsetMillis)
    assertIs<DecodedSpec.Tween>(d.animation)

    val i = infiniteRepeatable(
      keyframes<Float> {
        0f at 0
        1f at 300
      },
    )
    assertEquals("""{"infinite":[{"keyframes":[300,0,[[0,0,0],[0,300,1]]]},0,0,0]}""", i.wire.toString())
    val di = assertIs<DecodedSpec.Infinite>(i.wire.decode())
    assertEquals(false, di.reverse)
    assertIs<DecodedSpec.Keyframes>(di.animation)
  }

  @Test fun repeatableNeedsAtLeastOneIteration() {
    assertFailsWith<IllegalArgumentException> { repeatable(0, tween<Float>()) }
  }

  @Test fun specsCompareByValue() {
    assertEquals(
      keyframes<Float> {
        0f at 0
        1f at 100
      },
      keyframes<Float> {
        0f at 0
        1f at 100
      },
    )
    assertNotEquals(
      keyframes<Float> {
        0f at 0
        1f at 100
      },
      keyframes<Float> {
        0f at 0
        1f at 200
      },
    )
    assertEquals(infiniteRepeatable(tween<Float>(100)), infiniteRepeatable(tween<Float>(100)))
    assertNotEquals(infiniteRepeatable(tween<Float>(100)), infiniteRepeatable(tween<Float>(100), RepeatMode.Reverse))
    assertEquals(repeatable(2, tween<Float>(100)), repeatable(2, tween<Float>(100)))
  }
}
