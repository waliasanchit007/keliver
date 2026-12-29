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
package dev.keliver.compose.remote

import dev.keliver.compose.animation.core.AnimationSpec
import dev.keliver.compose.animation.core.wire
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/** The wire forms of a remote object's fields and arguments that are neither a primitive nor an enum's name. */
@KeliverGeneratedApi
public object RemoteValues {
  /** An `IntRange` as `[first,last]`. */
  public fun encode(range: IntRange): JsonElement = JsonArray(listOf(JsonPrimitive(range.first), JsonPrimitive(range.last)))

  /** An animation spec, as `ScrollState.animateScrollTo` sends it. */
  public fun encode(spec: AnimationSpec<*>): JsonElement = spec.wire.json

  /** The range [json] is, or null when it is none. */
  public fun intRange(json: JsonElement?): IntRange? {
    val ends = (json as? JsonArray)?.map { (it as? JsonPrimitive)?.intOrNull ?: return null } ?: return null
    return if (ends.size == 2) ends[0]..ends[1] else null
  }
}
