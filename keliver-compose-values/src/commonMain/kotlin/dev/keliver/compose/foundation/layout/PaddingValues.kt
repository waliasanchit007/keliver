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
package dev.keliver.compose.foundation.layout

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import dev.keliver.compose.ui.unit.Dp
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.wire.JsonCodec
import dev.keliver.compose.wire.toCompact
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive

/** The guest mirror of `androidx.compose.foundation.layout.PaddingValues`. Wire: `[s,t,e,b]`. */
@Immutable
@Serializable(with = PaddingValuesCodec::class)
public abstract class PaddingValues internal constructor() {
  public abstract val start: Dp
  public abstract val top: Dp
  public abstract val end: Dp
  public abstract val bottom: Dp
  override fun equals(other: Any?): Boolean =
    other is PaddingValues && other !is HostPaddingValues && other.start == start && other.top == top && other.end == end && other.bottom == bottom
  override fun hashCode(): Int = listOf(start, top, end, bottom).hashCode()
}

private class PaddingValuesImpl(
  override val start: Dp,
  override val top: Dp,
  override val end: Dp,
  override val bottom: Dp,
) : PaddingValues()

@Stable public fun PaddingValues(all: Dp): PaddingValues = PaddingValuesImpl(all, all, all, all)

@Stable public fun PaddingValues(horizontal: Dp = 0.dp, vertical: Dp = 0.dp): PaddingValues = PaddingValuesImpl(horizontal, vertical, horizontal, vertical)

@Stable
public fun PaddingValues(start: Dp = 0.dp, top: Dp = 0.dp, end: Dp = 0.dp, bottom: Dp = 0.dp): PaddingValues =
  PaddingValuesImpl(start, top, end, bottom)

public object PaddingValuesCodec : JsonCodec<PaddingValues>("dev.keliver.compose.PaddingValues") {
  // A host-resolved handle is a number (the guest's handle); values are `[s,t,e,b]`.
  override fun toJson(value: PaddingValues): JsonElement = if (value is HostPaddingValues) {
    JsonPrimitive(value.handle)
  } else {
    JsonArray(listOf(value.start, value.top, value.end, value.bottom).map { JsonPrimitive(it.value.toCompact()) })
  }
  override fun fromJson(json: JsonElement): PaddingValues = if (json is JsonArray) {
    json.map { Dp(it.jsonPrimitive.float) }.let { PaddingValuesImpl(it[0], it[1], it[2], it[3]) }
  } else {
    HostPaddingValues(json.jsonPrimitive.int)
  }
}

/**
 * A `PaddingValues` the host measures and resolves (MS4-09, U3): `Scaffold`'s `innerPadding`. The guest
 * names it with a [handle] and the host's renderer resolves the handle to the real value inside the
 * slot it was passed to, so `Modifier.padding(innerPadding)` and `contentPadding = innerPadding` take
 * effect on the host's first frame, with no prediction and no round trip. Its numbers are the host's:
 * reading them in the guest (`innerPadding.calculateTopPadding()`) waits for the host's report and is
 * an error until then.
 */
@Immutable
public class HostPaddingValues(public val handle: Int) : PaddingValues() {
  override val start: Dp get() = unresolved("start")
  override val top: Dp get() = unresolved("top")
  override val end: Dp get() = unresolved("end")
  override val bottom: Dp get() = unresolved("bottom")
  override fun equals(other: Any?): Boolean = other is HostPaddingValues && other.handle == handle
  override fun hashCode(): Int = handle
  override fun toString(): String = "HostPaddingValues($handle)"

  private fun unresolved(side: String): Nothing = throw UnsupportedOperationException(
    "Keliver: the $side of a host-measured PaddingValues (Scaffold's innerPadding) is known only to the host. " +
      "Pass it to Modifier.padding(innerPadding) or contentPadding = innerPadding; arithmetic on its values is not available yet.",
  )

  public companion object {
    private var next = 1

    /** A handle no other slot of this guest has. */
    public fun newHandle(): Int = next++
  }
}
