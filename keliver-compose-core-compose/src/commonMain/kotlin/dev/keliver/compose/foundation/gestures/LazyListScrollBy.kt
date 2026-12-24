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

package dev.keliver.compose.foundation.gestures

import dev.keliver.compose.animation.core.AnimationSpec
import dev.keliver.compose.animation.core.spring
import dev.keliver.compose.animation.core.wire
import dev.keliver.compose.foundation.ScrollState
import dev.keliver.compose.foundation.lazy.LazyListState
import dev.keliver.compose.foundation.lazy.grid.LazyGridState
import dev.keliver.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import dev.keliver.compose.foundation.pager.PagerState
import dev.keliver.compose.remote.RemoteObject
import dev.keliver.compose.remote.ScrollByMembers
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.float
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

// As Compose's `ScrollableState.scrollBy` and `animateScrollBy`: host commands that return what the state consumed, once it has.
// On a state nothing shows yet they wait until something does, as Compose's; its fields are current, or a frame behind, when they return.

public suspend fun LazyListState.scrollBy(value: Float): Float = remote.scroll(value, null)

public suspend fun LazyListState.animateScrollBy(value: Float, animationSpec: AnimationSpec<Float> = spring()): Float =
  remote.scroll(value, animationSpec)

public suspend fun LazyGridState.scrollBy(value: Float): Float = remote.scroll(value, null)

public suspend fun LazyGridState.animateScrollBy(value: Float, animationSpec: AnimationSpec<Float> = spring()): Float =
  remote.scroll(value, animationSpec)

public suspend fun LazyStaggeredGridState.scrollBy(value: Float): Float = remote.scroll(value, null)

public suspend fun LazyStaggeredGridState.animateScrollBy(value: Float, animationSpec: AnimationSpec<Float> = spring()): Float =
  remote.scroll(value, animationSpec)

public suspend fun PagerState.scrollBy(value: Float): Float = remote.scroll(value, null)

public suspend fun PagerState.animateScrollBy(value: Float, animationSpec: AnimationSpec<Float> = spring()): Float =
  remote.scroll(value, animationSpec)

public suspend fun ScrollState.scrollBy(value: Float): Float = scrollByWire(value, false, null)

public suspend fun ScrollState.animateScrollBy(value: Float, animationSpec: AnimationSpec<Float> = spring()): Float =
  scrollByWire(value, true, animationSpec.wire.json)

private suspend fun RemoteObject.scroll(value: Float, animationSpec: AnimationSpec<Float>?): Float {
  val args = buildJsonObject {
    put("value", JsonPrimitive(value))
    animationSpec?.let { put("spec", it.wire.json) }
  }
  val member = if (animationSpec != null) ScrollByMembers.ANIMATE_SCROLL_BY else ScrollByMembers.SCROLL_BY
  awaitBound()
  return call(member, args).jsonPrimitive.float
}
