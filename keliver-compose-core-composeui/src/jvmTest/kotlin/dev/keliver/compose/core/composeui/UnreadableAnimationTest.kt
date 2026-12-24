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

import androidx.compose.animation.core.InfiniteRepeatableSpec
import androidx.compose.animation.core.TweenSpec
import dev.keliver.compose.animation.EnterTransitionCodec
import dev.keliver.compose.animation.core.AnimationSpecWire
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json

/** Design §46: a newer guest's animation is a harmless one in a released host, never a throw. */
class UnreadableAnimationTest {
  private fun wire(json: String) = AnimationSpecWire(Json.parseToJsonElement(json))

  @Test fun aSpecThatCannotBeReadIsATween() {
    assertTrue(wire("7").toAnimationSpec<Float>() is TweenSpec<*>)
    assertTrue(wire("{\"tween\":[1]}").toAnimationSpec<Float>() is TweenSpec<*>)
  }

  @Test fun anUnknownKindInsideARepeatIsATweenThatRepeats() {
    val spec = wire("{\"infinite\":[{\"zz\":1},0,0,0]}").toAnimationSpec<Float>()
    assertTrue(spec is InfiniteRepeatableSpec<*>)
    assertTrue(spec.animation is TweenSpec<*>)
  }

  @Test fun anInfiniteReferenceWithoutAReadableLoopHoldsTheValue() {
    assertNull(wire("{\"zz\":1}").toInfiniteSpec<Float>())
    assertNull((null as AnimationSpecWire?).toInfiniteSpec<Float>())
  }

  @Test fun anUnreadableTransitionPartIsNoTransition() {
    val enter = Json.decodeFromString(EnterTransitionCodec, "[\"zz\",{\"fadeIn\":{}}]")
    assertEquals(androidx.compose.animation.EnterTransition.None, enter.toCompose())
  }
}
