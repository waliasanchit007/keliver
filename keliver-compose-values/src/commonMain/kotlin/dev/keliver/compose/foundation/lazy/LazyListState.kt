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
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import dev.keliver.compose.foundation.LocalContentVisit
import dev.keliver.compose.foundation.text.input.HandWrittenRemoteTypes
import dev.keliver.compose.foundation.text.input.LazyListStateMembers
import dev.keliver.compose.remote.RemoteObject
import dev.keliver.compose.remote.RemoteObjectWire
import dev.keliver.compose.wire.JsonCodec
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.WireMismatches
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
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
 * - **Guest to host:** [scrollToItem], [animateScrollToItem] and [requestScrollToItem] are commands of the list's remote object
 *   (before the list is composed, a command in its `state` property); the host runs them on the real state. The first two return
 *   when the host's scroll has, and a finger cancels the caller, as in Compose.
 * - **Host to guest:** [firstVisibleItemIndex], [firstVisibleItemScrollOffset], [canScrollBackward], [canScrollForward],
 *   [isScrollInProgress], [lastScrolledForward], [lastScrolledBackward] and [layoutInfo] are remote fields (§45.9). Index and offset come in one message, a consistent pair.
 *   The host always sends the values when a scroll ends (and after the first layout and any other change) and every 300 ms while one
 *   runs, so a first read in an event handler or an effect sees the settled values, or values at most that old during a scroll. A field a composition (or `derivedStateOf`, `snapshotFlow`) reads is
 *   observed from its first read **for the state's whole life** and reported each frame it changes (at most once a frame, never
 *   waited for by a scroll): there is no un-observing yet. A value is therefore at most one frame old during a scroll (plus the
 *   guest's queue), and equal to Compose's once the scroll has settled. The window of items the guest composes follows the
 *   viewport event, which predicts a fling's end; no public field reads it.
 *
 * `scrollBy` and `animateScrollBy` are extensions (`dev.keliver.compose.foundation.gestures`, as Compose's): host commands that
 * return what the list consumed (the fields are current when they return).
 *
 * Not mirrored, each a compile error that says so: `interactionSource`, `dispatchRawDelta`, `scrollIndicatorState`.
 */
@Stable
public class LazyListState(
  firstVisibleItemIndex: Int = 0,
  firstVisibleItemScrollOffset: Int = 0,
) {
  private val initialIndex = firstVisibleItemIndex
  private val initialOffset = firstVisibleItemScrollOffset

  /**
   * The first item of the window the list composes, as the viewport event says: during a fling, where it will come to rest (the
   * lazy runtime's own business, never what [firstVisibleItemIndex] says).
   */
  @KeliverGeneratedApi
  public var windowIndex: Int by mutableIntStateOf(firstVisibleItemIndex)
    private set

  // The position of the last viewport event that was not a fling's prediction: what the public fields fall back to.
  private var realIndex: Int by mutableIntStateOf(firstVisibleItemIndex)
  private var realOffset: Int by mutableIntStateOf(firstVisibleItemScrollOffset)

  /** The guest's name for this state (never 0): the host remembers the last command it ran per id (`CommandLedger`). */
  private val stateId: Int = Random.nextInt().let { if (it == 0) 1 else it }

  /**
   * The host's real state's field reports (§45.9). The host always reports the values once the list has been still (the restorable
   * fields, the first time too); a field a composition reads is observed from its first read, for the state's life, and reported each
   * frame it changes. Every list is named "ll": nothing on the host looks a list up by name (it has no per-frame members), and
   * the wire of a list stays the same from one run to the next (the editor canvas compares it with the compiled screen's).
   */
  @KeliverGeneratedApi
  public val remote: RemoteObject = RemoteObject(
    "ll",
    HandWrittenRemoteTypes.LazyListState,
    "LazyListState",
    restore = listOf(
      LazyListStateMembers.FirstVisibleItemScrollOffset,
      LazyListStateMembers.CanScrollBackward,
      LazyListStateMembers.CanScrollForward,
      LazyListStateMembers.IsScrollInProgress,
      LazyListStateMembers.LayoutInfo,
      LazyListStateMembers.FirstVisibleItemIndex,
      LazyListStateMembers.LastScrolledForward,
      LazyListStateMembers.LastScrolledBackward,
    ),
  ).apply {
    whenGone(LazyListStateMembers.IsScrollInProgress) { JsonPrimitive(false) }
    secondWidget = {
      WireMismatches.reportOnce(LazyListState::class) {
        "one LazyListState is on two lists at the same time. Each list scrolls on its own, and the state tells the position of " +
          "whichever moved last. Give each list a rememberLazyListState() of its own"
      }
    }
  }

  // Where the host's state of the list that shows this one starts, and which of the states shown at that place this is ([shownAt]).
  private var turn = 0
  private var shown = false

  /** The item the list that shows this state starts at: the window's first. */
  @KeliverGeneratedApi
  public var startIndex: Int = firstVisibleItemIndex
    private set
  private var startOffset = firstVisibleItemScrollOffset

  /** The last command that ran, or that a list's host has had since: a list that shows this state later does not start at its target. */
  @KeliverGeneratedApi
  public var ranCommand: Int = 0
    private set

  /**
   * A list starts to show this state, as the [turn]th state at its place (0: the first). The host's new real state starts where
   * this one was last reported, as Compose's (one object, whoever shows it) would be. Called once for each showing, before [wire]
   * is read; it reads nothing observed.
   */
  @KeliverGeneratedApi
  public fun shownAt(turn: Int) {
    this.turn = turn
    shown = true
    Snapshot.withoutReadObservation {
      startIndex = knownIndex()
      startOffset = knownOffset()
    }
  }

  // `peek` does not observe: neither saving nor showing the state must start per-frame reports.
  private fun knownIndex(): Int = remote.peek(LazyListStateMembers.FirstVisibleItemIndex)?.jsonPrimitive?.intOrNull ?: realIndex

  private fun knownOffset(): Int = remote.peek(LazyListStateMembers.FirstVisibleItemScrollOffset)?.jsonPrimitive?.intOrNull ?: realOffset

  /** A scroll while no list shows this state: it is there from now on, as Compose's is, and the next list starts there. */
  private fun movedUnshown(index: Int, scrollOffset: Int) {
    val offset = scrollOffset.coerceAtLeast(0)
    realIndex = index
    realOffset = offset
    remote.preset(LazyListStateMembers.FirstVisibleItemIndex, JsonPrimitive(index))
    remote.preset(LazyListStateMembers.FirstVisibleItemScrollOffset, JsonPrimitive(offset))
  }

  /** Whether a widget's binding composes this state, i.e. the host reports it (a group without remote objects does not). */
  private fun reported(): Boolean = remote.isBound

  /**
   * The index of the first visible item. Reported with [firstVisibleItemScrollOffset] in one message, so the two are a consistent
   * pair, during a fling and an animated scroll too (never the fling's predicted end). Read by a composition: at most one frame old.
   * Not read before: where the list came to rest, or, during a scroll, where it was at most 300 ms ago.
   */
  public val firstVisibleItemIndex: Int
    get() {
      val v = remote.read(LazyListStateMembers.FirstVisibleItemIndex)?.jsonPrimitive?.intOrNull
      // The offset comes with every report of the index, so the two stay one pair; a reader of the index alone is not sent
      // the offset's changes (a scroll-to-top button pays per item, not per frame).
      if (reported()) remote.observeAlong(LazyListStateMembers.FirstVisibleItemScrollOffset)
      // Before the host's first report of the fields (a frame after the list's first layout), or when the viewport is newer
      // than a value nobody reads, the viewport's.
      return v ?: realIndex
    }

  /** The scroll offset of the first visible item; the pair of [firstVisibleItemIndex] (same report, same age). */
  public val firstVisibleItemScrollOffset: Int
    get() {
      val v = remote.read(LazyListStateMembers.FirstVisibleItemScrollOffset)?.jsonPrimitive?.intOrNull
      if (reported()) remote.observe(LazyListStateMembers.FirstVisibleItemIndex)
      return v ?: realOffset
    }

  /** The index of the last visible item, as the host last reported it (Compose: `layoutInfo`). */
  @KeliverGeneratedApi
  public var lastVisibleItemIndex: Int by mutableIntStateOf(firstVisibleItemIndex)
    private set

  /** As Compose's: whether the list can scroll towards its start. Read by a composition, it follows the host every frame. */
  public val canScrollBackward: Boolean
    get() = remote.read(LazyListStateMembers.CanScrollBackward)?.jsonPrimitive?.booleanOrNull
      ?: (realIndex > 0 || realOffset > 0)

  /** As Compose's: whether the list can scroll towards its end (false until the host's first report). */
  public val canScrollForward: Boolean
    get() = remote.read(LazyListStateMembers.CanScrollForward)?.jsonPrimitive?.booleanOrNull ?: false

  /** As Compose's: whether a scroll (a drag, a fling, an animated scroll) is running on the host (false until the host's first report). */
  public val isScrollInProgress: Boolean
    get() = remote.read(LazyListStateMembers.IsScrollInProgress)?.jsonPrimitive?.booleanOrNull ?: false

  /** As Compose's: whether the last scroll was towards the end (false until the host's first report). */
  public val lastScrolledForward: Boolean
    get() = remote.read(LazyListStateMembers.LastScrolledForward)?.jsonPrimitive?.booleanOrNull ?: false

  /** As Compose's: whether the last scroll was towards the start (false until the host's first report). */
  public val lastScrolledBackward: Boolean
    get() = remote.read(LazyListStateMembers.LastScrolledBackward)?.jsonPrimitive?.booleanOrNull ?: false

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
      // Parsed once per report: every read of one report is the same object (`LaunchedEffect(state.layoutInfo)` keys on it).
      if (json !== parsedFrom || parsed == null) {
        parsedFrom = json
        parsed = layoutInfoFromJson(json, { itemKeyOf(it) }) { remote.observe(LazyListStateMembers.LayoutOffsets) }
      }
      return parsed!!
    }

  private var parsedFrom: JsonElement? = null
  private var parsed: LazyListLayoutInfo? = null

  private var command: ScrollCommand? by mutableStateOf(null)

  // The command runs on the list's remote object (awaited), so the list's wire does not carry it: it only moves the guest's window.
  private var commandOnObject = false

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
      // The host reports the settled values of every bound list; observed fields are reported each frame.
      val fields = remote.wire.takeIf { reported() || it.observed.isNotEmpty() }
      val sent = command.takeUnless { commandOnObject }
      return LazyListStateWire(initialIndex, initialOffset, sent, if (sent != null) stateId else 0, fields, turn, startIndex, startOffset)
    }

  @Deprecated(NOT_MIRRORED, level = DeprecationLevel.ERROR)
  public val interactionSource: Nothing get() = error("not remote")

  @Deprecated(NOT_MIRRORED, level = DeprecationLevel.ERROR)
  public val scrollIndicatorState: Nothing get() = error("not remote")

  @Deprecated(NOT_MIRRORED, level = DeprecationLevel.ERROR)
  public fun dispatchRawDelta(delta: Float): Nothing = error("not remote")

  /** As Compose's: at the next layout, without cancelling or waiting; a running scroll is cancelled by the host's state. */
  public fun requestScrollToItem(index: Int, scrollOffset: Int = 0) {
    val onObject = remote.isBound
    move(index, scrollOffset, animated = false, onObject = onObject)
    if (onObject) {
      remote.send(LazyListStateMembers.RequestScrollToItem, scrollArgs(index, scrollOffset))
    } else {
      movedUnshown(index, scrollOffset)
    }
  }

  /** As Compose's: returns when the host's list has scrolled (before a list shows this state: once one does and has); a finger cancels the caller. */
  public suspend fun scrollToItem(index: Int, scrollOffset: Int = 0) {
    scroll(index, scrollOffset, animated = false)
  }

  /** As [scrollToItem], animated by the host. */
  public suspend fun animateScrollToItem(index: Int, scrollOffset: Int = 0) {
    scroll(index, scrollOffset, animated = true)
  }

  private fun scrollArgs(index: Int, scrollOffset: Int) = buildJsonObject {
    put("index", index)
    put("offset", scrollOffset)
  }

  /** Tells the guest's window of a scroll; [onObject] false: the list's wire carries the command to the host. */
  private fun move(index: Int, scrollOffset: Int, animated: Boolean, onObject: Boolean) {
    require(index >= 0) { "Index should be non-negative ($index)" }
    // 0 is never sent: it is the id a list that has not run a command yet holds.
    lastCommandId = (lastCommandId + 1).let { if (it == 0) 1 else it }
    commandOnObject = onObject
    if (onObject) ranCommand = lastCommandId
    command = ScrollCommand(lastCommandId, index, scrollOffset, animated)
  }

  private suspend fun scroll(index: Int, scrollOffset: Int, animated: Boolean) {
    require(index >= 0) { "Index should be non-negative ($index)" }
    var asked: ScrollCommand? = null
    if (!remote.isBound && !shown && !firstViewport.isCompleted) {
      // No list has shown this state: the call waits for the first one, as Compose's. A jump travels with that list, so it opens at
      // the item (Compose's opens at its start and jumps); an animated scroll starts once the list is there.
      if (!animated) {
        move(index, scrollOffset, animated = false, onObject = false)
        asked = command
      }
      awaitList(asked)
    }
    // Not bound: nothing composes the list now (or this group's host has no list objects), so the command travels in the wire.
    val onObject = remote.isBound
    if (asked == null) move(index, scrollOffset, animated, onObject)
    if (onObject) {
      // A jump that opened the list is asked again: it moves nothing, and its answer brings the values the caller reads next.
      val member = if (animated) LazyListStateMembers.AnimateScrollToItem else LazyListStateMembers.ScrollToItem
      remote.call(member, scrollArgs(index, scrollOffset))
    } else if (asked == null) {
      // A state that a list has shown moves at once, as Compose's.
      if (shown) movedUnshown(index, scrollOffset)
      withFrameNanos { }
    }
  }

  /** The host's first viewport of this state: what a list of a group without remote objects says instead of binding [remote]. */
  private val firstViewport = CompletableDeferred<Unit>()

  /** Returns once a list shows this state. A caller cancelled before that takes the command it [asked] for back, as Compose's scroll never ran. */
  private suspend fun awaitList(asked: ScrollCommand?) {
    try {
      coroutineScope {
        val bound = launch { remote.awaitBound() }
        select {
          bound.onJoin { }
          firstViewport.onAwait { }
        }
        bound.cancel()
      }
    } catch (e: CancellationException) {
      if (asked != null && command === asked && !remote.isBound) command = null
      throw e
    }
  }

  /**
   * Called by the list with the host's viewport. [firstOffset] -1 says it is a fling's prediction (where it will rest), which
   * moves the guest's window only: no public field follows it.
   */
  @KeliverGeneratedApi
  public fun onHostViewport(firstIndex: Int, lastIndex: Int, firstOffset: Int) {
    windowIndex = firstIndex
    lastVisibleItemIndex = lastIndex
    ranCommand = command?.id ?: 0
    firstViewport.complete(Unit)
    if (firstOffset < 0) return
    realIndex = firstIndex
    realOffset = firstOffset
    // A value the host sent when the list was last still is older than this; a field nobody reads takes this one.
    remote.forgetUnobserved(LazyListStateMembers.FirstVisibleItemIndex)
    remote.forgetUnobserved(LazyListStateMembers.FirstVisibleItemScrollOffset)
    remote.forgetUnobserved(LazyListStateMembers.CanScrollBackward)
  }

  public companion object {
    private const val NOT_MIRRORED =
      "Keliver: this LazyListState member is not available to the guest: it is a delta, an interaction stream or an " +
        "indicator of the host's real state, not reported or commanded (use scrollToItem/animateScrollToItem, " +
        "firstVisibleItemScrollOffset, canScrollForward/Backward, isScrollInProgress or layoutInfo)"

    /**
     * As Compose's `LazyListState.Saver`: saves the position (and the last command's id), so a
     * restored guest starts where the host last reported, without a command to re-run.
     */
    public val Saver: Saver<LazyListState, *> = listSaver(
      save = { listOf(it.knownIndex(), it.knownOffset(), it.lastCommandId) },
      restore = { LazyListState(it[0], it[1]).apply { lastCommandId = it[2] } },
    )
  }
}

/** As `androidx.compose.foundation.lazy.rememberLazyListState`: saved and restored with [LazyListState.Saver]. */
@Composable
public fun rememberLazyListState(
  initialFirstVisibleItemIndex: Int = 0,
  initialFirstVisibleItemScrollOffset: Int = 0,
): LazyListState = rememberSaveable(LocalContentVisit.current, saver = LazyListState.Saver) {
  LazyListState(initialFirstVisibleItemIndex, initialFirstVisibleItemScrollOffset)
}

/**
 * A programmatic scroll; [id] grows by one per command from a random start (never 0), so the host
 * runs each once, even after a restore that kept the host's saved state but not the guest's.
 */
@Immutable
@KeliverGeneratedApi
public class ScrollCommand(public val id: Int, public val index: Int, public val offset: Int, public val animated: Boolean) {
  override fun equals(other: Any?): Boolean =
    other is ScrollCommand && other.id == id && other.index == index && other.offset == offset && other.animated == animated
  override fun hashCode(): Int = id
  override fun toString(): String = "ScrollCommand($id, $index, $offset, animated=$animated)"
}

/**
 * The wire value of a [LazyListState]: where the host's state starts, and the latest command.
 * Wire: `{"i":0,"o":0}`, with `"c":[id,index,offset,animated]` once the guest has scrolled, and (§45.9) `"r"`, the
 * [RemoteObjectWire] of the fields a composition reads, once it reads one (absent from every older bundle: a host reads it as no fields).
 * `"p":[turn,index,offset]` when the state was shown before or takes turns with another ([turn] tells the host that the list got
 * another state, which starts at [startIndex], [startOffset]); absent, it is turn 0 at the initial position.
 */
@Immutable
@Serializable(with = LazyListStateWireCodec::class)
public class LazyListStateWire(
  public val initialIndex: Int,
  public val initialOffset: Int,
  public val command: ScrollCommand?,
  public val stateId: Int = 0,
  public val fields: RemoteObjectWire? = null,
  public val turn: Int = 0,
  public val startIndex: Int = initialIndex,
  public val startOffset: Int = initialOffset,
) {
  override fun equals(other: Any?): Boolean =
    other is LazyListStateWire &&
      other.initialIndex == initialIndex &&
      other.initialOffset == initialOffset &&
      other.command == command &&
      other.stateId == stateId &&
      other.fields == fields &&
      other.turn == turn &&
      other.startIndex == startIndex &&
      other.startOffset == startOffset
  override fun hashCode(): Int = (((initialIndex * 31 + initialOffset) * 31 + (command?.hashCode() ?: 0)) * 31 + stateId) * 31 + (fields?.hashCode() ?: 0)
  override fun toString(): String =
    "LazyListStateWire($initialIndex, $initialOffset, $command, state=$stateId, fields=$fields, turn=$turn, start=$startIndex, $startOffset)"
}

@KeliverGeneratedApi
public object LazyListStateWireCodec : JsonCodec<LazyListStateWire>("dev.keliver.compose.LazyListState") {
  override fun harmless(): LazyListStateWire = LazyListStateWire(0, 0, null)

  override fun toJson(value: LazyListStateWire): JsonElement = buildJsonObject {
    put("i", value.initialIndex)
    put("o", value.initialOffset)
    if (value.stateId != 0) put("s", value.stateId)
    value.command?.let { c -> put("c", JsonArray(listOf(JsonPrimitive(c.id), JsonPrimitive(c.index), JsonPrimitive(c.offset), JsonPrimitive(c.animated)))) }
    value.fields?.let { put("r", Json.encodeToJsonElement(RemoteObjectWire.serializer(), it)) }
    if (value.turn != 0 || value.startIndex != value.initialIndex || value.startOffset != value.initialOffset) {
      put("p", JsonArray(listOf(JsonPrimitive(value.turn), JsonPrimitive(value.startIndex), JsonPrimitive(value.startOffset))))
    }
  }

  override fun fromJson(json: JsonElement): LazyListStateWire {
    val o = json.jsonObject
    val c = o["c"]?.takeIf { it != JsonNull }?.jsonArray?.let {
      ScrollCommand(it[0].jsonPrimitive.int, it[1].jsonPrimitive.int, it[2].jsonPrimitive.int, it[3].jsonPrimitive.boolean)
    }
    val fields = o["r"]?.takeIf { it != JsonNull }?.let { Json.decodeFromJsonElement(RemoteObjectWire.serializer(), it) }
    val index = o.getValue("i").jsonPrimitive.int
    val offset = o.getValue("o").jsonPrimitive.int
    val start = o["p"]?.takeIf { it != JsonNull }?.jsonArray?.map { it.jsonPrimitive.int } ?: listOf(0, index, offset)
    return LazyListStateWire(index, offset, c, o["s"]?.jsonPrimitive?.int ?: 0, fields, start[0], start[1], start[2])
  }
}
