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

package dev.keliver.compose.foundation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import dev.keliver.compose.animation.core.AnimationSpec
import dev.keliver.compose.animation.core.spring
import dev.keliver.compose.animation.core.wire
import dev.keliver.compose.foundation.text.input.HandWrittenRemoteTypes
import dev.keliver.compose.remote.RemoteObject
import dev.keliver.compose.remote.ScrollByMembers
import dev.keliver.compose.wire.JsonCodec
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlin.random.Random
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** The tags of a [ScrollState]'s fields and commands (the remote object's, shared by the guest and the host). */
@KeliverGeneratedApi
public object ScrollStateMembers {
  /** `value`: it changes on every scrolled frame. */
  public const val VALUE: Int = 1

  /** `maxValue`; [UNBOUNDED] stands for `Int.MAX_VALUE` (before the first layout). */
  public const val MAX_VALUE: Int = 2

  /** `viewportSize`. */
  public const val VIEWPORT_SIZE: Int = 3

  /**
   * [CAN_SCROLL_BACKWARD], [CAN_SCROLL_FORWARD], [IN_PROGRESS] and the last-scrolled flags: a field of its own, so a reader pays
   * only when one flips.
   */
  public const val FLAGS: Int = 4

  public const val CAN_SCROLL_BACKWARD: Int = 1
  public const val CAN_SCROLL_FORWARD: Int = 2
  public const val IN_PROGRESS: Int = 4
  public const val LAST_SCROLLED_FORWARD: Int = 8
  public const val LAST_SCROLLED_BACKWARD: Int = 16

  /** `scrollTo(value)` and `animateScrollTo(value, spec)`. */
  public const val SCROLL_TO: Int = 10
  public const val ANIMATE_SCROLL_TO: Int = 11

  /** The largest value the report's words carry (a larger `maxValue` reads as `Int.MAX_VALUE`). */
  public const val UNBOUNDED: Int = 0xFFFFFF
}

/**
 * What a host sends of a scroll state: a modifier's event carries Ints. A field is sent as ONE event, [direct]: a
 * non-negative Int with bit 15 set, which no handle has (a chain has fewer than 32768 event slots), carrying the value, the
 * report element's slot and the field. It needs no handle event, and the host's queue replaces an undelivered one of the same
 * slot and field with the newer. What a command consumed, and a field whose slot does not fit, are words `payload * 8 + kind`
 * followed by the handle (never zero, which is the command acknowledgements' kind word). Pure, so the guest and the host share it.
 */
@KeliverGeneratedApi
public object ScrollStateWords {
  private const val KIND_VALUE = 1
  private const val KIND_MAX = 2
  private const val KIND_VIEWPORT = 3
  private const val KIND_CONSUMED = 4
  private const val KIND_CONSUMED_NEGATIVE = 5
  private const val KIND_FLAGS = 6
  private const val MAX_PAYLOAD = 0x0FFFFFFF
  private const val FRACTION = 256f

  private const val DIRECT = 0x8000
  private const val VALUE_BITS = 0xFFFFFF

  /** The largest slot a [direct] event can name. */
  public const val MAX_DIRECT_SLOT: Int = 15

  /** The single event of field [member] with [value] (clamped to 24 bits) for the report element in [slot]. */
  public fun direct(member: Int, value: Int, slot: Int): Int {
    require(slot in 0..MAX_DIRECT_SLOT) { "slot $slot does not fit a direct event" }
    val payload = value.coerceIn(0, VALUE_BITS) or (slot shl 24) or ((member - 1) shl 28)
    return ((payload ushr 15) shl 16) or DIRECT or (payload and (DIRECT - 1))
  }

  /** Whether [event] is a [direct] one (a handle never is). */
  public fun isDirect(event: Int): Boolean = event >= 0 && event and DIRECT != 0

  private fun payloadOf(event: Int): Int = ((event ushr 16) shl 15) or (event and (DIRECT - 1))

  public fun slotOf(event: Int): Int = (payloadOf(event) ushr 24) and MAX_DIRECT_SLOT

  public fun memberOf(event: Int): Int = (payloadOf(event) ushr 28) + 1

  public fun valueOf(event: Int): Int = payloadOf(event) and VALUE_BITS

  /** The word of field [member] (`VALUE`, `MAX_VALUE`, `VIEWPORT_SIZE` or `FLAGS`) with [value]. */
  public fun field(member: Int, value: Int): Int = when (member) {
    ScrollStateMembers.VALUE -> pack(value.coerceIn(0, MAX_PAYLOAD), KIND_VALUE)
    ScrollStateMembers.MAX_VALUE -> pack(value.coerceIn(0, ScrollStateMembers.UNBOUNDED), KIND_MAX)
    ScrollStateMembers.FLAGS -> pack(value.coerceIn(0, MAX_PAYLOAD), KIND_FLAGS)
    else -> pack(value.coerceIn(0, MAX_PAYLOAD), KIND_VIEWPORT)
  }

  /** The word of what a scroll command consumed (pixels, to 1/256). */
  public fun consumed(pixels: Float): Int = pack(
    (kotlin.math.abs(pixels) * FRACTION).toLong().coerceAtMost(MAX_PAYLOAD.toLong()).toInt(),
    if (pixels < 0f) KIND_CONSUMED_NEGATIVE else KIND_CONSUMED,
  )

  private fun pack(payload: Int, kind: Int): Int = payload * 8 + kind

  /** Applies [word] to [fields]; returns the consumed pixels if it is a consumed word. */
  internal fun decode(word: Int, fields: MutableMap<Int, JsonElement>): Float? {
    val payload = word ushr 3
    when (word and 7) {
      KIND_VALUE -> fields[ScrollStateMembers.VALUE] = JsonPrimitive(payload)
      KIND_FLAGS -> fields[ScrollStateMembers.FLAGS] = JsonPrimitive(payload)
      KIND_MAX -> fields[ScrollStateMembers.MAX_VALUE] = JsonPrimitive(payload)
      KIND_VIEWPORT -> fields[ScrollStateMembers.VIEWPORT_SIZE] = JsonPrimitive(payload)
      KIND_CONSUMED -> return payload / FRACTION
      KIND_CONSUMED_NEGATIVE -> return -(payload / FRACTION)
    }
    return null
  }
}

/**
 * The guest's handle on a host-owned `androidx.compose.foundation.ScrollState`
 * (docs/COMPOSE_GENERATOR_DESIGN.md §10, §45.9). The host creates the real state where the first scroll modifier or widget that
 * takes this one renders, from [initial] (or, when this state is shown again, from the position last reported), and every place that
 * takes it shares that one state.
 *
 * - **Host to guest:** [value], [maxValue], [viewportSize], [canScrollForward], [canScrollBackward] and [isScrollInProgress] are
 *   remote fields. The host sends them when the state is first shown and as soon as a scroll ends, so a first read in
 *   an event handler or an effect sees the last settled values. A field a composition (or `derivedStateOf`, `snapshotFlow`) reads
 *   is observed from its first read for the state's whole life and reported each frame it changes (never waited for by a scroll).
 *   So a value is at most one frame old during a scroll (plus the guest's queue) and equal to Compose's once it has settled. A first
 *   read of an unwatched field during a scroll answers where it was at most 300 ms ago (the host says so that often while it scrolls).
 * - **Guest to host:** [scrollTo], [animateScrollTo] and the `scrollBy`, `animateScrollBy` extensions are host commands that
 *   return when the host's call returned.
 * - **Before the host's first report:** `value` is [initial], `maxValue` is `Int.MAX_VALUE` (as Compose's before its first layout).
 *
 * Not mirrored, each a compile error that says so: `interactionSource`, `dispatchRawDelta`, `scroll { }`.
 */
@Stable
public class ScrollState(public val initial: Int) {
  private var command: ScrollStateCommand? by mutableStateOf(null)

  /** The guest's name for this state (never 0): the host keys its real state and the last command it ran by it. */
  @KeliverGeneratedApi
  public val stateId: Int = Random.nextInt().let { if (it == 0) 1 else it }

  /** The sequence of the last command this state issued on the property (1, 2, 3, ...; the host runs each once). */
  private var lastCommandId = 0

  /** The host's reports and the commands of a state that a report element is bound to. */
  @KeliverGeneratedApi
  public val remote: RemoteObject = RemoteObject(
    "ss$stateId",
    HandWrittenRemoteTypes.ScrollState,
    "ScrollState",
    restore = listOf(ScrollStateMembers.VALUE, ScrollStateMembers.FLAGS, ScrollStateMembers.MAX_VALUE, ScrollStateMembers.VIEWPORT_SIZE),
  ).apply {
    whenGone(ScrollStateMembers.FLAGS) { flags -> JsonPrimitive(flags.jsonPrimitive.int and ScrollStateMembers.IN_PROGRESS.inv()) }
  }

  // The position a new host state starts at: the last one reported, taken only while nothing shows this state (so a recomposition
  // does not change the property a shown widget holds).
  private var startAt = initial

  /** What the scroll modifier sends as its `state` property; reading it subscribes to new commands. */
  public val wire: ScrollStateWire
    get() {
      if (!remote.isBound) startAt = knownValue()
      return ScrollStateWire(startAt, command, stateId)
    }

  private fun knownValue(): Int =
    Snapshot.withoutReadObservation { remote.peek(ScrollStateMembers.VALUE)?.jsonPrimitive?.intOrNull ?: startAt }

  private fun flags(): Int? = remote.read(ScrollStateMembers.FLAGS)?.jsonPrimitive?.intOrNull

  public val value: Int get() = remote.read(ScrollStateMembers.VALUE)?.jsonPrimitive?.intOrNull ?: startAt

  public val maxValue: Int
    get() {
      val max = remote.read(ScrollStateMembers.MAX_VALUE)?.jsonPrimitive?.intOrNull ?: return Int.MAX_VALUE
      return if (max >= ScrollStateMembers.UNBOUNDED) Int.MAX_VALUE else max
    }

  public val viewportSize: Int get() = remote.read(ScrollStateMembers.VIEWPORT_SIZE)?.jsonPrimitive?.intOrNull ?: 0

  public val canScrollBackward: Boolean
    get() = flags()?.let { it and ScrollStateMembers.CAN_SCROLL_BACKWARD != 0 } ?: (startAt > 0)

  public val canScrollForward: Boolean
    get() = flags()?.let { it and ScrollStateMembers.CAN_SCROLL_FORWARD != 0 } ?: true

  public val isScrollInProgress: Boolean get() = flags()?.let { it and ScrollStateMembers.IN_PROGRESS != 0 } ?: false

  public val lastScrolledForward: Boolean get() = flags()?.let { it and ScrollStateMembers.LAST_SCROLLED_FORWARD != 0 } ?: false

  public val lastScrolledBackward: Boolean get() = flags()?.let { it and ScrollStateMembers.LAST_SCROLLED_BACKWARD != 0 } ?: false

  /** One field's [ScrollStateWords.direct] event. */
  @KeliverGeneratedApi
  public fun onHostField(member: Int, value: Int) {
    remote.onHostReport(dev.keliver.compose.remote.RemoteReport(fields = mapOf(member to JsonPrimitive(value))))
  }

  /**
   * Scrolls the host's state to [value] (px, clamped by the host) and returns what it consumed once it has. While nothing shows
   * the state, the command travels with the next property sent and [value] is returned.
   */
  public suspend fun scrollTo(value: Int): Float = scroll(ScrollStateMembers.SCROLL_TO, value, animated = false, null)

  /** As [scrollTo], animated by the host with [animationSpec] (Compose's default spring). */
  public suspend fun animateScrollTo(value: Int, animationSpec: AnimationSpec<Float> = spring()) {
    scroll(ScrollStateMembers.ANIMATE_SCROLL_TO, value, animated = true, animationSpec.wire.json)
  }

  private suspend fun scroll(member: Int, value: Int, animated: Boolean, spec: JsonElement?): Float {
    if (remote.isBound && remoteReports) {
      val args = buildJsonObject {
        put("value", value)
        spec?.let { put("spec", it) }
      }
      return consumed(remote.call(member, args))
    }
    // A host of a group without reports (the property's command), or nothing composed yet.
    lastCommandId++
    command = ScrollStateCommand(lastCommandId, value, animated)
    // As Compose's: the state says where it was told to go, until the host says where it went.
    remote.preset(ScrollStateMembers.VALUE, JsonPrimitive(value))
    withFrameNanos { }
    return value.toFloat()
  }

  /** Set by the report element's split: this group's host runs commands on the remote object. */
  private var remoteReports = false

  @KeliverGeneratedApi
  public fun reportsFromHost() {
    remoteReports = true
  }

  /** The host's words (see [ScrollStateWords]): field reports, and what the last command consumed. */
  @KeliverGeneratedApi
  public fun onHostWords(words: IntArray) {
    val fields = LinkedHashMap<Int, JsonElement>()
    for (w in words) ScrollStateWords.decode(w, fields)?.let { lastConsumed = it }
    if (fields.isNotEmpty()) remote.onHostReport(dev.keliver.compose.remote.RemoteReport(fields = fields))
  }

  private var lastConsumed = 0f

  private fun consumed(result: JsonElement): Float =
    (result as? JsonPrimitive)?.takeIf { it != JsonNull }?.float ?: lastConsumed

  /** `scrollBy` and `animateScrollBy` (extensions, as Compose's). */
  @KeliverGeneratedApi
  public suspend fun scrollByWire(value: Float, animated: Boolean, animationSpec: JsonElement?): Float {
    val args = buildJsonObject {
      put("value", value)
      animationSpec?.let { put("spec", it) }
    }
    val member = if (animated) ScrollByMembers.ANIMATE_SCROLL_BY else ScrollByMembers.SCROLL_BY
    remote.awaitBound()
    return consumed(remote.call(member, args))
  }

  @Deprecated(NOT_REPORTED, level = DeprecationLevel.ERROR)
  public val interactionSource: Nothing get() = error("not remote")

  @Deprecated(NOT_REPORTED, level = DeprecationLevel.ERROR)
  public fun dispatchRawDelta(delta: Float): Nothing = error("not remote")

  @Deprecated(NOT_REPORTED, level = DeprecationLevel.ERROR)
  public suspend fun scroll(block: suspend () -> Unit): Nothing = error("not remote")

  public companion object {
    private const val NOT_REPORTED =
      "Keliver: this ScrollState member is not available to the guest: it is a delta or an interaction stream of the host's state; " +
        "use value, maxValue, viewportSize, canScrollForward/Backward, isScrollInProgress, scrollTo or scrollBy"

    /** As Compose's `ScrollState.Saver`: the position last reported. */
    public val Saver: Saver<ScrollState, *> = Saver<ScrollState, Int>(
      // `peek` does not observe: saving must not start per-frame reports.
      save = { it.knownValue() },
      restore = { ScrollState(it) },
    )
  }
}

/** As `androidx.compose.foundation.rememberScrollState`: saved and restored with [ScrollState.Saver]. */
@Composable
public fun rememberScrollState(initial: Int = 0): ScrollState =
  rememberSaveable(LocalContentVisit.current, saver = ScrollState.Saver) { ScrollState(initial) }

/** A programmatic scroll; [id] grows by one per command (never 0), so the host runs each once. */
@Immutable
@dev.keliver.compose.wire.KeliverGeneratedApi
public class ScrollStateCommand(public val id: Int, public val value: Int, public val animated: Boolean) {
  override fun equals(other: Any?): Boolean = other is ScrollStateCommand && other.id == id && other.value == value && other.animated == animated
  override fun hashCode(): Int = id
  override fun toString(): String = "ScrollStateCommand($id, $value, animated=$animated)"
}

/**
 * The wire value of a [ScrollState]: where the host's state starts, the guest's id of the state (every place that takes it shares
 * one host state), and the latest property command. Wire: `{"i":0,"s":id}`, with `"c":[id,value,animated]` once one was sent this way.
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
    val c = value.command
    if (c == null && value.stateId == 0) return JsonPrimitive(value.initial)
    return buildJsonObject {
      put("i", value.initial)
      if (value.stateId != 0) put("s", value.stateId)
      if (c != null) put("c", JsonArray(listOf(JsonPrimitive(c.id), JsonPrimitive(c.value), JsonPrimitive(c.animated))))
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

  // The id is this process's, so it is not part of the value written: the editor's document holds the initial offset.
  override fun toJson(value: ScrollState): JsonElement = JsonPrimitive(value.initial)
  override fun fromJson(json: JsonElement): ScrollState = ScrollState(ScrollStateWireCodec.fromJson(json).initial)
}
