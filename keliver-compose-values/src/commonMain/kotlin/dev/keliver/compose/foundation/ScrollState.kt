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
package dev.keliver.compose.foundation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import dev.keliver.compose.wire.JsonCodec
import kotlin.random.Random
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * The guest's handle on a host-owned `androidx.compose.foundation.ScrollState`
 * (docs/COMPOSE_GENERATOR_DESIGN.md §10). The host creates the real state where the scroll modifier
 * renders, from [initial], with Compose's own `rememberScrollState` saver (the position survives the host
 * being re-created in one process; across a new process the host's saved keys do not match yet, because the
 * host keys each widget by identity, and this state's position is not reported to the guest to restore from).
 *
 * - **Guest to host (MS4-15):** [scrollTo] and [animateScrollTo] are commands carried in the modifier's
 *   `state` property ([wire]); the host runs each once on the real state. Like `LazyListState`'s, each
 *   suspends for one frame, not until the host has scrolled.
 * - **Host to guest:** none yet. Every widget has a `modifierEvent` back to the guest, but it carries no
 *   payload today, so `value`, `maxValue` and the other members are errors that say so. Making this state
 *   a remote object whose report rides a payload on that event is the way to give the guest its position
 *   (and a restore on the guest's side); until then use a
 *   [LazyListState][dev.keliver.compose.foundation.lazy.LazyListState] where the screen needs the position.
 * - **Re-created host state:** each command carries a sequence the guest increments, and the host
 *   remembers the last one it ran per [stateId] (`CommandLedger`), so a host state made afresh under this
 *   live guest does not run the last command again. Such a state starts at [initial] (or where Compose's
 *   own saver restores it).
 */
@Stable
public class ScrollState(public val initial: Int) {
  private var command: ScrollStateCommand? by mutableStateOf(null)

  /**
   * The guest's name for this state (never 0): the host remembers the last command sequence it ran per
   * state id, so a host state made afresh under this live guest does not run [command] again.
   */
  private val stateId: Int = Random.nextInt().let { if (it == 0) 1 else it }

  /** The sequence of the last command this state issued (1, 2, 3, ...; the host runs each once). */
  private var lastCommandId = 0

  /** What the scroll modifier sends as its `state` property; reading it subscribes to new commands. */
  public val wire: ScrollStateWire get() = ScrollStateWire(initial, command, if (command != null) stateId else 0)

  /**
   * Scrolls the host's state to [value] (px, clamped by the host). Returns [value]: the host cannot report
   * back how much it consumed (a scroll modifier's event has no payload yet), so this is the request, not
   * Compose's consumed amount.
   */
  public suspend fun scrollTo(value: Int): Float {
    scroll(value, animated = false)
    return value.toFloat()
  }

  /** As [scrollTo], animated by the host with Compose's default spring. */
  public suspend fun animateScrollTo(value: Int) {
    scroll(value, animated = true)
  }

  private suspend fun scroll(value: Int, animated: Boolean) {
    lastCommandId++
    command = ScrollStateCommand(lastCommandId, value, animated)
    withFrameNanos { }
  }

  @Deprecated(NOT_REPORTED, level = DeprecationLevel.ERROR)
  public val value: Nothing get() = error("not remote")

  @Deprecated(NOT_REPORTED, level = DeprecationLevel.ERROR)
  public val maxValue: Nothing get() = error("not remote")

  @Deprecated(NOT_REPORTED, level = DeprecationLevel.ERROR)
  public val isScrollInProgress: Nothing get() = error("not remote")

  @Deprecated(NOT_REPORTED, level = DeprecationLevel.ERROR)
  public val canScrollForward: Nothing get() = error("not remote")

  @Deprecated(NOT_REPORTED, level = DeprecationLevel.ERROR)
  public val canScrollBackward: Nothing get() = error("not remote")

  @Deprecated(NOT_REPORTED, level = DeprecationLevel.ERROR)
  public val lastScrolledForward: Nothing get() = error("not remote")

  @Deprecated(NOT_REPORTED, level = DeprecationLevel.ERROR)
  public val lastScrolledBackward: Nothing get() = error("not remote")

  @Deprecated(NOT_REPORTED, level = DeprecationLevel.ERROR)
  public val viewportSize: Nothing get() = error("not remote")

  @Deprecated(NOT_REPORTED, level = DeprecationLevel.ERROR)
  public val interactionSource: Nothing get() = error("not remote")

  @Deprecated(NOT_REPORTED, level = DeprecationLevel.ERROR)
  public fun dispatchRawDelta(delta: Float): Nothing = error("not remote")

  @Deprecated(NOT_REPORTED, level = DeprecationLevel.ERROR)
  public suspend fun scroll(block: suspend () -> Unit): Nothing = error("not remote")

  public companion object {
    private const val NOT_REPORTED =
      "Keliver: this ScrollState member is not available to the guest: the host's state is not reported back " +
        "(a scroll modifier's event has no payload yet); use scrollTo/animateScrollTo, or a LazyListState where the screen needs the position"

    @Deprecated(NOT_REPORTED, level = DeprecationLevel.ERROR)
    public val Saver: Nothing get() = error("not remote")
  }
}

@Composable
public fun rememberScrollState(initial: Int = 0): ScrollState = remember { ScrollState(initial) }

/** A programmatic scroll; [id] grows by one per command (never 0), so the host runs each once. */
@Immutable
@dev.keliver.compose.wire.KeliverGeneratedApi
public class ScrollStateCommand(public val id: Int, public val value: Int, public val animated: Boolean) {
  override fun equals(other: Any?): Boolean = other is ScrollStateCommand && other.id == id && other.value == value && other.animated == animated
  override fun hashCode(): Int = id
  override fun toString(): String = "ScrollStateCommand($id, $value, animated=$animated)"
}

/**
 * The wire value of a [ScrollState]: where the host's state starts, and the latest command. Wire: the
 * initial offset alone (`0`) until the guest has scrolled, then `{"i":0,"c":[id,value,animated]}`.
 */
@Immutable
@Serializable(with = ScrollStateWireCodec::class)
public class ScrollStateWire(public val initial: Int, public val command: ScrollStateCommand?, public val stateId: Int = 0) {
  override fun equals(other: Any?): Boolean =
    other is ScrollStateWire && other.initial == initial && other.command == command && other.stateId == stateId
  override fun hashCode(): Int = (initial * 31 + (command?.hashCode() ?: 0)) * 31 + stateId
  override fun toString(): String = "ScrollStateWire($initial, $command, state=$stateId)"
}

@dev.keliver.compose.wire.KeliverGeneratedApi
public object ScrollStateWireCodec : JsonCodec<ScrollStateWire>("dev.keliver.compose.ScrollState") {
  override fun harmless(): ScrollStateWire = ScrollStateWire(0, null)

  override fun toJson(value: ScrollStateWire): JsonElement {
    val c = value.command ?: return JsonPrimitive(value.initial)
    return buildJsonObject {
      put("i", value.initial)
      if (value.stateId != 0) put("s", value.stateId)
      put("c", JsonArray(listOf(JsonPrimitive(c.id), JsonPrimitive(c.value), JsonPrimitive(c.animated))))
    }
  }

  override fun fromJson(json: JsonElement): ScrollStateWire {
    if (json is JsonPrimitive) return ScrollStateWire(json.jsonPrimitive.int, null)
    val o: JsonObject = json.jsonObject
    val c = o["c"]?.takeIf { it != JsonNull }?.jsonArray?.let { ScrollStateCommand(it[0].jsonPrimitive.int, it[1].jsonPrimitive.int, it[2].jsonPrimitive.boolean) }
    return ScrollStateWire(o.getValue("i").jsonPrimitive.int, c, o["s"]?.jsonPrimitive?.int ?: 0)
  }
}

/** The editor and the host read the initial offset of a guest [ScrollState] by this codec (its commands are not editable). */
@dev.keliver.compose.wire.KeliverGeneratedApi
public object ScrollStateCodec : JsonCodec<ScrollState>("dev.keliver.compose.ScrollState") {
  override fun harmless(): ScrollState = ScrollState(0)
  override fun toJson(value: ScrollState): JsonElement = ScrollStateWireCodec.toJson(value.wire)
  override fun fromJson(json: JsonElement): ScrollState = ScrollState(ScrollStateWireCodec.fromJson(json).initial)
}
