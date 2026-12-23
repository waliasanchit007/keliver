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

package dev.keliver.compose.foundation.lazy

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import dev.keliver.compose.foundation.text.input.HandWrittenRemoteTypes
import dev.keliver.compose.foundation.text.input.LazyListStateMembers
import dev.keliver.compose.remote.RemoteObject
import dev.keliver.compose.remote.RemoteObjectWire
import dev.keliver.compose.wire.JsonCodec
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlin.random.Random
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * The guest's handle on a host-owned `androidx.compose.foundation.lazy.LazyListState`
 * (docs/COMPOSE_GENERATOR_DESIGN.md §10). The host creates the real state where the list renders.
 *
 * - **Guest to host:** [scrollToItem] and [animateScrollToItem] are commands carried in the list's
 *   `state` property ([wire]); the host runs them on the real state. Each suspends for one frame,
 *   not until the host has scrolled (Gate B, part b, decides whether completion is reported).
 * - **Host to guest:** [firstVisibleItemIndex] follows the host's viewport, which the list reports when its first or
 *   last visible item changes (the same event moves the guest's window of composed items). Every other field
 *   ([firstVisibleItemScrollOffset], [canScrollBackward], [canScrollForward], [isScrollInProgress], [layoutInfo]) is
 *   a remote field (§45.8): the host reports it only while a composition reads it, from its first read, each frame
 *   it changes (at most once a frame, never waited for by a scroll). A value is therefore at most one frame old
 *   during a scroll, and equal to Compose's once the scroll has settled. A field nobody reads costs nothing; the
 *   first read costs one frame (the value before the host's first report is the viewport's, or false/empty).
 *
 * Not mirrored, each a compile error that says so: `interactionSource`, `requestScrollToItem`, `scrollBy`,
 * `dispatchRawDelta`, `animateScrollBy` (a scroll by pixels is not a command of this state yet), `lastScrolledForward`,
 * `lastScrolledBackward`, `scrollIndicatorState`.
 */
@Stable
public class LazyListState(
  firstVisibleItemIndex: Int = 0,
  firstVisibleItemScrollOffset: Int = 0,
) {
  private val initialIndex = firstVisibleItemIndex
  private val initialOffset = firstVisibleItemScrollOffset

  /** The index of the first visible item, as the host last reported it. */
  public var firstVisibleItemIndex: Int by mutableIntStateOf(firstVisibleItemIndex)
    private set

  private var viewportOffset: Int by mutableIntStateOf(firstVisibleItemScrollOffset)

  /** The guest's name for this state (never 0): the host remembers the last command it ran per id (`CommandLedger`). */
  private val stateId: Int = Random.nextInt().let { if (it == 0) 1 else it }

  /**
   * The host's real state's field reports, for the fields a composition reads (§45.8): a field is observed from its first read, and
   * the host reports it each frame it changes, never before it is read. Named by [id] from [stateId], so no id from the counter is used.
   */
  @KeliverGeneratedApi
  public val remote: RemoteObject = RemoteObject("ll$stateId", HandWrittenRemoteTypes.LazyListState, "LazyListState")

  /**
   * The scroll offset of the first visible item. Not read: the host reports it with the viewport, when the first or last visible item
   * changes. Read by a composition (the top bar's shadow, a scroll-to-top button): the host reports it every frame it changes
   * (the value is at most one frame old), so the offset is never stale.
   */
  public val firstVisibleItemScrollOffset: Int
    get() = remote.read(LazyListStateMembers.FirstVisibleItemScrollOffset)?.jsonPrimitive?.intOrNull ?: viewportOffset

  /** The index of the last visible item, as the host last reported it (Compose: `layoutInfo`). */
  @KeliverGeneratedApi
  public var lastVisibleItemIndex: Int by mutableIntStateOf(firstVisibleItemIndex)
    private set

  /** As Compose's: whether the list can scroll towards its start. Read by a composition, it follows the host every frame. */
  public val canScrollBackward: Boolean
    get() = remote.read(LazyListStateMembers.CanScrollBackward)?.jsonPrimitive?.booleanOrNull
      ?: (firstVisibleItemIndex > 0 || viewportOffset > 0)

  /** As Compose's: whether the list can scroll towards its end (false until the host's first report). */
  public val canScrollForward: Boolean
    get() = remote.read(LazyListStateMembers.CanScrollForward)?.jsonPrimitive?.booleanOrNull ?: false

  /** As Compose's: whether a scroll (a drag, a fling, an animated scroll) is running on the host (false until the host's first report). */
  public val isScrollInProgress: Boolean
    get() = remote.read(LazyListStateMembers.IsScrollInProgress)?.jsonPrimitive?.booleanOrNull ?: false

  /**
   * Resolves the guest's key for an item index (the list's content block); set by the list's window. The host reports only
   * indices, offsets and sizes: the keys are the guest's own.
   */
  @KeliverGeneratedApi
  public var itemKeyOf: (Int) -> Any = { it }

  /**
   * As Compose's `layoutInfo`: the host's items on screen, the total count and the viewport. Read by a composition, the host reports
   * it every frame it changes (so it is at most one frame old, and equal to Compose's once a scroll settled); before the host's first
   * report it is empty.
   */
  public val layoutInfo: LazyListLayoutInfo
    get() {
      val json = remote.read(LazyListStateMembers.LayoutInfo)
      return layoutInfoFromJson(json, itemKeyOf)
    }

  private var command: ScrollCommand? by mutableStateOf(null)

  /**
   * The id of the last command this state issued. A new state starts from a random id and a
   * restored one from its saved id, so neither reuses an id the host has already run: the host
   * keeps the id it ran across its own save and restore, which a guest that was not restored (an
   * Android process death keeps the host's saved state but not the guest's) cannot know.
   */
  private var lastCommandId = Random.nextInt()

  /** The latest programmatic scroll, read by the guest's window of composed items. */
  @KeliverGeneratedApi
  public val pendingScroll: ScrollCommand? get() = command

  /** What the list sends as its `state` property; reading it subscribes to new commands. */
  @KeliverGeneratedApi
  public val wire: LazyListStateWire
    get() {
      // The fields the guest reads, once any is: a list nobody reads sends the wire it always did.
      val fields = remote.wire.takeIf { it.observed.isNotEmpty() }
      return LazyListStateWire(initialIndex, initialOffset, command, if (command != null) stateId else 0, fields)
    }

  @Deprecated(NOT_MIRRORED, level = DeprecationLevel.ERROR)
  public val interactionSource: Nothing get() = error("not remote")

  @Deprecated(NOT_MIRRORED, level = DeprecationLevel.ERROR)
  public val lastScrolledForward: Nothing get() = error("not remote")

  @Deprecated(NOT_MIRRORED, level = DeprecationLevel.ERROR)
  public val lastScrolledBackward: Nothing get() = error("not remote")

  @Deprecated(NOT_MIRRORED, level = DeprecationLevel.ERROR)
  public val scrollIndicatorState: Nothing get() = error("not remote")

  @Deprecated(NOT_MIRRORED, level = DeprecationLevel.ERROR)
  public fun requestScrollToItem(index: Int, scrollOffset: Int = 0): Nothing = error("not remote")

  @Deprecated(NOT_MIRRORED, level = DeprecationLevel.ERROR)
  public fun dispatchRawDelta(delta: Float): Nothing = error("not remote")

  @Deprecated(NOT_MIRRORED, level = DeprecationLevel.ERROR)
  public suspend fun scrollBy(value: Float): Nothing = error("not remote")

  @Deprecated(NOT_MIRRORED, level = DeprecationLevel.ERROR)
  public suspend fun animateScrollBy(value: Float): Nothing = error("not remote")

  public suspend fun scrollToItem(index: Int, scrollOffset: Int = 0) {
    scroll(index, scrollOffset, animated = false)
  }

  public suspend fun animateScrollToItem(index: Int, scrollOffset: Int = 0) {
    scroll(index, scrollOffset, animated = true)
  }

  private suspend fun scroll(index: Int, scrollOffset: Int, animated: Boolean) {
    require(index >= 0) { "Index should be non-negative ($index)" }
    // 0 is never sent: it is the id a list that has not run a command yet holds.
    lastCommandId = (lastCommandId + 1).let { if (it == 0) 1 else it }
    command = ScrollCommand(lastCommandId, index, scrollOffset, animated)
    withFrameNanos { }
  }

  /** Called by the list with the host's viewport. */
  @KeliverGeneratedApi
  public fun onHostViewport(firstIndex: Int, lastIndex: Int, firstOffset: Int) {
    firstVisibleItemIndex = firstIndex
    lastVisibleItemIndex = lastIndex
    viewportOffset = firstOffset
  }

  public companion object {
    private const val NOT_MIRRORED =
      "Keliver: this LazyListState member is not available to the guest: it is a pixel scroll, an interaction stream or a " +
        "last-direction flag of the host's real state, not yet reported or commanded (use scrollToItem/animateScrollToItem, " +
        "firstVisibleItemScrollOffset, canScrollForward/Backward, isScrollInProgress or layoutInfo)"

    /**
     * As Compose's `LazyListState.Saver`: saves the position (and the last command's id), so a
     * restored guest starts where the host last reported, without a command to re-run.
     */
    public val Saver: Saver<LazyListState, *> = listSaver(
      save = { listOf(it.firstVisibleItemIndex, it.viewportOffset, it.lastCommandId) },
      restore = { LazyListState(it[0], it[1]).apply { lastCommandId = it[2] } },
    )
  }
}

/** As `androidx.compose.foundation.lazy.rememberLazyListState`: saved and restored with [LazyListState.Saver]. */
@Composable
public fun rememberLazyListState(
  initialFirstVisibleItemIndex: Int = 0,
  initialFirstVisibleItemScrollOffset: Int = 0,
): LazyListState = rememberSaveable(saver = LazyListState.Saver) {
  LazyListState(initialFirstVisibleItemIndex, initialFirstVisibleItemScrollOffset)
}

/**
 * A programmatic scroll; [id] grows by one per command from a random start (never 0), so the host
 * runs each once, even after a restore that kept the host's saved state but not the guest's.
 */
@Immutable
public class ScrollCommand(public val id: Int, public val index: Int, public val offset: Int, public val animated: Boolean) {
  override fun equals(other: Any?): Boolean =
    other is ScrollCommand && other.id == id && other.index == index && other.offset == offset && other.animated == animated
  override fun hashCode(): Int = id
  override fun toString(): String = "ScrollCommand($id, $index, $offset, animated=$animated)"
}

/**
 * The wire value of a [LazyListState]: where the host's state starts, and the latest command.
 * Wire: `{"i":0,"o":0}`, with `"c":[id,index,offset,animated]` once the guest has scrolled, and (§45.8) `"r"`, the
 * [RemoteObjectWire] of the fields a composition reads, once it reads one (absent from every older bundle: a host reads it as no fields).
 */
@Immutable
@Serializable(with = LazyListStateWireCodec::class)
public class LazyListStateWire(
  public val initialIndex: Int,
  public val initialOffset: Int,
  public val command: ScrollCommand?,
  public val stateId: Int = 0,
  public val fields: RemoteObjectWire? = null,
) {
  override fun equals(other: Any?): Boolean =
    other is LazyListStateWire &&
      other.initialIndex == initialIndex &&
      other.initialOffset == initialOffset &&
      other.command == command &&
      other.stateId == stateId &&
      other.fields == fields
  override fun hashCode(): Int = (((initialIndex * 31 + initialOffset) * 31 + (command?.hashCode() ?: 0)) * 31 + stateId) * 31 + (fields?.hashCode() ?: 0)
  override fun toString(): String = "LazyListStateWire($initialIndex, $initialOffset, $command, state=$stateId, fields=$fields)"
}

public object LazyListStateWireCodec : JsonCodec<LazyListStateWire>("dev.keliver.compose.LazyListState") {
  override fun toJson(value: LazyListStateWire): JsonElement = buildJsonObject {
    put("i", value.initialIndex)
    put("o", value.initialOffset)
    if (value.stateId != 0) put("s", value.stateId)
    value.command?.let { c -> put("c", JsonArray(listOf(JsonPrimitive(c.id), JsonPrimitive(c.index), JsonPrimitive(c.offset), JsonPrimitive(c.animated)))) }
    value.fields?.let { put("r", Json.encodeToJsonElement(RemoteObjectWire.serializer(), it)) }
  }

  override fun fromJson(json: JsonElement): LazyListStateWire {
    val o = json.jsonObject
    val c = o["c"]?.takeIf { it != JsonNull }?.jsonArray?.let {
      ScrollCommand(it[0].jsonPrimitive.int, it[1].jsonPrimitive.int, it[2].jsonPrimitive.int, it[3].jsonPrimitive.boolean)
    }
    val fields = o["r"]?.takeIf { it != JsonNull }?.let { Json.decodeFromJsonElement(RemoteObjectWire.serializer(), it) }
    return LazyListStateWire(o.getValue("i").jsonPrimitive.int, o.getValue("o").jsonPrimitive.int, c, o["s"]?.jsonPrimitive?.int ?: 0, fields)
  }
}
