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
@file:OptIn(KeliverGeneratedApi::class)

package dev.keliver.compose.animation

import dev.keliver.compose.animation.core.LinearEasing
import dev.keliver.compose.animation.core.tween
import dev.keliver.compose.ui.unit.IntOffset
import dev.keliver.compose.ui.unit.IntSize
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * MS4-20c (design §36): the transition's JSON is frozen with 0.5.0, and no lock pins it, so these goldens do. The host's
 * decoder is pinned against the same texts by core-composeui's `ContentTransformDecodeTest`.
 */
class ContentTransformWireTest {
  @Test fun aFadeTransitionWithNoSizeTransform() {
    val t = (fadeIn(tween(100, easing = LinearEasing)) togetherWith fadeOut(tween(50, easing = LinearEasing))).using(null)
    assertEquals(
      """{"enter":[{"fadeIn":{"spec":{"tween":[100,0,"linear"]},"alpha":0}}],""" +
        """"exit":[{"fadeOut":{"spec":{"tween":[50,0,"linear"]},"alpha":0}}],"z":0,"size":null}""",
      t.toWire().toString(),
    )
  }

  @Test fun slidesCarryTheirDirectionCodeAndTheZIndexAndTheSizeTransformAreSent() {
    val scope = animatedContentTransitionScope(0, 1)
    val spec = tween<IntOffset>(300, easing = LinearEasing)
    val t = (
      scope.slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.Left, spec) togetherWith
        scope.slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.End, spec)
      ).using(SizeTransform(clip = false) { _, _ -> tween<IntSize>(200, easing = LinearEasing) })
    t.targetContentZIndex = 1f
    assertEquals(
      """{"enter":[{"slideIntoContainer":{"spec":{"tween":[300,0,"linear"]},"towards":0}}],""" +
        """"exit":[{"slideOutOfContainer":{"spec":{"tween":[300,0,"linear"]},"towards":5}}],""" +
        """"z":1,"size":{"clip":false,"spec":{"tween":[200,0,"linear"]}}}""",
      t.toWire().toString(),
    )
  }

  @Test fun aSizeTransformWhoseSpecDependsOnTheSizesIsRefused() {
    val t = (fadeIn() togetherWith fadeOut()).using(
      SizeTransform { from, _ -> tween<IntSize>(from.width + 100, easing = LinearEasing) },
    )
    val e = assertFailsWith<IllegalArgumentException> { t.toWire() }
    assertEquals(true, "depends on the sizes" in e.message.orEmpty(), e.message)
  }
}
