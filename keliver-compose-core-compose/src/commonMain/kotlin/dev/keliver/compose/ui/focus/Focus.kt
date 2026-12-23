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
@file:Suppress("unused")

package dev.keliver.compose.ui.focus

import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.setValue
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.core.compose.ExtraFocusPropertiesImpl
import dev.keliver.compose.core.compose.ExtraFocusRequesterImpl
import dev.keliver.compose.core.compose.ExtraFocusRestorerImpl
import dev.keliver.compose.core.compose.ExtraOnFocusChangedImpl
import dev.keliver.compose.core.compose.ExtraOnFocusEventImpl
import dev.keliver.compose.foundation.text.input.HandWrittenRemoteTypes
import dev.keliver.compose.internal.ModifierFeatureElement
import dev.keliver.compose.internal.ModifierRemoteElement
import dev.keliver.compose.internal.ModifierWordsEventElement
import dev.keliver.compose.remote.RemoteCommandException
import dev.keliver.compose.remote.RemoteObject
import dev.keliver.compose.ui.Modifier
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/*
 * MS4-44, focus. The guest's `FocusRequester` and `FocusManager` are remote objects (G2's runtime,
 * written by hand): a command is sent to the host and run there once, on the real object. Compose's
 * `captureFocus`, `freeFocus`, `requestFocus(direction)`, `saveFocusedChild`, `restoreFocusedChild` and
 * `moveFocus` return a Boolean answered at once; the host's answer cannot be waited for in composition,
 * so here they are sent without waiting and return Unit (provisional, MS4-44's decision list).
 * `FocusProperties.onEnter` and `onExit` run per focus move on the host and stay compile errors.
 */

/** Compose's `FocusDirection`, with Compose's own numbers (they cross the wire). */
public class FocusDirection internal constructor(internal val value: Int) {
  override fun equals(other: Any?): Boolean = other is FocusDirection && other.value == value
  override fun hashCode(): Int = value
  override fun toString(): String = "FocusDirection($value)"

  public companion object {
    public val Next: FocusDirection = FocusDirection(1)
    public val Previous: FocusDirection = FocusDirection(2)
    public val Left: FocusDirection = FocusDirection(3)
    public val Right: FocusDirection = FocusDirection(4)
    public val Up: FocusDirection = FocusDirection(5)
    public val Down: FocusDirection = FocusDirection(6)
    public val Enter: FocusDirection = FocusDirection(7)
    public val Exit: FocusDirection = FocusDirection(8)
  }
}

/** What `onFocusChanged` and `onFocusEvent` tell the guest. */
public interface FocusState {
  public val isFocused: Boolean
  public val hasFocus: Boolean
  public val isCaptured: Boolean
}

internal class FocusStateImpl(private val word: Int) : FocusState {
  override val isFocused: Boolean get() = word and 1 != 0
  override val hasFocus: Boolean get() = word and 2 != 0
  override val isCaptured: Boolean get() = word and 4 != 0
  override fun equals(other: Any?): Boolean = other is FocusStateImpl && other.word == word
  override fun hashCode(): Int = word
  override fun toString(): String = "FocusState(isFocused=$isFocused, hasFocus=$hasFocus, isCaptured=$isCaptured)"
}

/** The guest's proxy of a host `FocusRequester`. Pass it to `Modifier.focusRequester`; commands work once that composed. */
@Stable
public class FocusRequester private constructor(special: String?) {
  public constructor() : this(null)

  internal val remote: RemoteObject = RemoteObject(RemoteObject.nextId(), HandWrittenRemoteTypes.FocusRequester, "FocusRequester")

  /** The name the host knows this requester by: its id, or `Default` / `Cancel`. */
  internal val name: String = special ?: remote.id

  internal val reports = FocusReports("FocusRequester")

  /** Asks the host to move focus to the element this requester is on. */
  public fun requestFocus() {
    send(FocusRemoteMembers.RequestFocus, FocusDirection.Enter.value)
  }

  /** As [requestFocus], entering in [focusDirection]; sent, not awaited (Compose returns a Boolean). */
  public fun requestFocus(focusDirection: FocusDirection) {
    send(FocusRemoteMembers.RequestFocus, focusDirection.value)
  }

  /** Captures focus on this requester's element; sent, not awaited (Compose returns a Boolean). */
  public fun captureFocus() {
    send(FocusRemoteMembers.CaptureFocus, 0)
  }

  /** Frees captured focus; sent, not awaited (Compose returns a Boolean). */
  public fun freeFocus() {
    send(FocusRemoteMembers.FreeFocus, 0)
  }

  /** Saves the focused child, for [restoreFocusedChild]; sent, not awaited. */
  public fun saveFocusedChild() {
    send(FocusRemoteMembers.SaveFocusedChild, 0)
  }

  /** Restores the child [saveFocusedChild] saved; sent, not awaited (Compose returns a Boolean). */
  public fun restoreFocusedChild() {
    send(FocusRemoteMembers.RestoreFocusedChild, 0)
  }

  private fun send(member: Int, direction: Int) {
    check(this !== Default && this !== Cancel) { "FocusRequester.$name is not a requester to call: it only goes in focusProperties" }
    sendOrSay(remote, reports, member, buildJsonObject { put("direction", direction) })
  }

  public companion object {
    /** In `focusProperties`: the default focus order. */
    public val Default: FocusRequester = FocusRequester(FocusRemoteMembers.Default)

    /** In `focusProperties`: cancels the focus move. */
    public val Cancel: FocusRequester = FocusRequester(FocusRemoteMembers.Cancel)

    /** Sixteen new requesters, for destructuring: `val (a, b) = remember { FocusRequester.createRefs() }`. */
    public fun createRefs(): FocusRequesterFactory = FocusRequesterFactory
  }
}

/** [FocusRequester.createRefs]'s result: each `componentN` is a new requester. */
public object FocusRequesterFactory {
  public operator fun component1(): FocusRequester = FocusRequester()
  public operator fun component2(): FocusRequester = FocusRequester()
  public operator fun component3(): FocusRequester = FocusRequester()
  public operator fun component4(): FocusRequester = FocusRequester()
  public operator fun component5(): FocusRequester = FocusRequester()
  public operator fun component6(): FocusRequester = FocusRequester()
  public operator fun component7(): FocusRequester = FocusRequester()
  public operator fun component8(): FocusRequester = FocusRequester()
  public operator fun component9(): FocusRequester = FocusRequester()
  public operator fun component10(): FocusRequester = FocusRequester()
  public operator fun component11(): FocusRequester = FocusRequester()
  public operator fun component12(): FocusRequester = FocusRequester()
  public operator fun component13(): FocusRequester = FocusRequester()
  public operator fun component14(): FocusRequester = FocusRequester()
  public operator fun component15(): FocusRequester = FocusRequester()
  public operator fun component16(): FocusRequester = FocusRequester()
}

/** What a `focusProperties` block sets (the fields a guest block can set; `onEnter` and `onExit` are host-per-move). */
public class FocusProperties internal constructor() {
  internal var canFocusSet: Boolean? = null
  internal val requesters = HashMap<String, FocusRequester>()

  public var canFocus: Boolean
    get() = canFocusSet ?: true
    set(value) {
      canFocusSet = value
    }

  private fun slot(name: String) = object : kotlin.properties.ReadWriteProperty<Any?, FocusRequester> {
    override fun getValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>): FocusRequester = requesters[name] ?: FocusRequester.Default
    override fun setValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>, value: FocusRequester) {
      requesters[name] = value
    }
  }

  public var next: FocusRequester by slot("next")
  public var previous: FocusRequester by slot("previous")
  public var up: FocusRequester by slot("up")
  public var down: FocusRequester by slot("down")
  public var left: FocusRequester by slot("left")
  public var right: FocusRequester by slot("right")
  public var start: FocusRequester by slot("start")
  public var end: FocusRequester by slot("end")

  @Deprecated("Keliver: FocusProperties.onEnter runs on the host on every focus move, and a guest block cannot answer it per move. Use focusRequester and requestFocus from a click, or FocusManager.moveFocus.", level = DeprecationLevel.ERROR)
  public var onEnter: Any?
    get() = error("not remote")
    set(value) = error("not remote")

  @Deprecated("Keliver: FocusProperties.onExit runs on the host on every focus move, and a guest block cannot answer it per move. Use focusRequester and requestFocus from a click, or FocusManager.moveFocus.", level = DeprecationLevel.ERROR)
  public var onExit: Any?
    get() = error("not remote")
    set(value) = error("not remote")
}

/** `Modifier.focusRequester`: makes [focusRequester] ask the host for the focus of the element this modifier is on. */
@OptIn(ExperimentalKeliverHostFeaturesApi::class)
public fun Modifier.focusRequester(focusRequester: FocusRequester): Modifier =
  then(
    ModifierRemoteElement(
      KeliverHostFeatures.FOCUS_1,
      "Modifier.focusRequester",
      focusRequester.remote,
      factory = { wire, handle -> ExtraFocusRequesterImpl(requester = wire, onReport = handle) },
      onFailed = focusRequester.reports::say,
    ),
  )

/** `Modifier.onFocusChanged`: [onFocusChanged] is called with the host's `FocusState` when it changes. */
@OptIn(ExperimentalKeliverHostFeaturesApi::class)
public fun Modifier.onFocusChanged(onFocusChanged: (FocusState) -> Unit): Modifier =
  then(
    ModifierWordsEventElement(
      KeliverHostFeatures.FOCUS_1,
      "Modifier.onFocusChanged",
      { words -> onFocusChanged(FocusStateImpl(words.firstOrNull() ?: 0)) },
      identity = onFocusChanged,
    ) { handle -> ExtraOnFocusChangedImpl(onFocusChanged = handle) },
  )

/** `Modifier.onFocusEvent`: [onFocusEvent] is called with the host's `FocusState` on every focus event. */
@OptIn(ExperimentalKeliverHostFeaturesApi::class)
public fun Modifier.onFocusEvent(onFocusEvent: (FocusState) -> Unit): Modifier =
  then(
    ModifierWordsEventElement(
      KeliverHostFeatures.FOCUS_1,
      "Modifier.onFocusEvent",
      { words -> onFocusEvent(FocusStateImpl(words.firstOrNull() ?: 0)) },
      identity = onFocusEvent,
    ) { handle -> ExtraOnFocusEventImpl(onFocusEvent = handle) },
  )

/** `Modifier.focusProperties`: [scope] runs here, in the guest, and what it set is sent. */
@OptIn(ExperimentalKeliverHostFeaturesApi::class)
public fun Modifier.focusProperties(scope: FocusProperties.() -> Unit): Modifier {
  val p = FocusProperties().apply(scope)
  fun name(key: String) = p.requesters[key]?.name ?: ""
  return then(
    ModifierFeatureElement(
      KeliverHostFeatures.FOCUS_1,
      "Modifier.focusProperties",
      ExtraFocusPropertiesImpl(
        canFocus = when (p.canFocusSet) {
          null -> -1
          true -> 1
          false -> 0
        },
        next = name("next"),
        previous = name("previous"),
        up = name("up"),
        down = name("down"),
        left = name("left"),
        right = name("right"),
        start = name("start"),
        end = name("end"),
      ),
    ),
  )
}

/** `Modifier.focusRestorer`: restores the last focused child, else focuses [fallback] (the default order when null). */
@OptIn(ExperimentalKeliverHostFeaturesApi::class)
public fun Modifier.focusRestorer(fallback: FocusRequester? = null): Modifier =
  then(
    ModifierFeatureElement(
      KeliverHostFeatures.FOCUS_1,
      "Modifier.focusRestorer",
      ExtraFocusRestorerImpl(fallback = fallback?.name ?: FocusRemoteMembers.Default),
    ),
  )

/** Compose's `FocusManager`: clears focus or moves it. */
public interface FocusManager {
  public fun clearFocus(force: Boolean = false)

  /** Sent, not awaited (Compose returns whether focus moved). */
  public fun moveFocus(focusDirection: FocusDirection)
}

internal class FocusManagerProxy : FocusManager {
  val remote: RemoteObject = RemoteObject(RemoteObject.nextId(), HandWrittenRemoteTypes.FocusManager, "FocusManager")
  val reports = FocusReports("FocusManager")

  override fun clearFocus(force: Boolean) {
    sendOrSay(remote, reports, FocusRemoteMembers.ClearFocus, buildJsonObject { put("force", force) })
  }

  override fun moveFocus(focusDirection: FocusDirection) {
    sendOrSay(remote, reports, FocusRemoteMembers.MoveFocus, buildJsonObject { put("direction", focusDirection.value) })
  }
}

/** Sends a command; before any widget carries the object it cannot reach a host, which is said once, not thrown into a click handler. */
private fun sendOrSay(remote: RemoteObject, reports: FocusReports, member: Int, args: kotlinx.serialization.json.JsonObject) {
  try {
    remote.send(member, args)
  } catch (e: RemoteCommandException) {
    reports.say("the command was not sent: ${e.message}")
  }
}

/**
 * A guest composition's `FocusManager` (one per composition: [FocusManagerHolder.scope], keyed by the
 * composition's composer). The widget that carries its wire is chosen by
 * [dev.keliver.compose.internal.rememberModifierEvents] ([FocusScope.carrier]). Reset between tests with
 * [FocusManagerHolder.reset].
 */
internal object FocusManagerHolder {
  /** The scopes by composition key (the composition's composer), made when a screen asks for `LocalFocusManager`. */
  // A plain map on purpose: this runs in a guest, and every composition of one guest runs on the guest's
  // single dispatcher (Zipline's JS thread; a jvm test is one thread too), so access is confined to one
  // thread. (`published` is snapshot state, as the stubs read it from their compositions.)
  private val scopes = HashMap<Any, FocusScope>()

  /** The scopes whose manager is published (set once composed): the stubs of that composition read this. */
  val published = mutableStateMapOf<Any, FocusScope>()

  /** spike/core-cost: [published] without a snapshot read (it misses a manager published after a stub composed). */
  private val plainPublished = HashMap<Any, FocusScope>()
  fun plain(key: Any): FocusScope? = if (plainPublished.isEmpty()) null else plainPublished[key]

  /**
   * spike/core-cost: the one widget of each composition that subscribes to [published] (by its [ChainGenerations]), so the
   * others need not. The first stub that composes takes it: parents compose first, so it is normally the outermost widget and
   * leaves last. When it left and no other stub composed before a screen asks for the manager, or the carrier leaves: [nobodyReads].
   */
  private val readers = HashMap<Any, Any>()

  /** Whether the stub [me] reads the snapshot state: it is the reader, there is none, or a manager is published. */
  fun reads(key: Any, me: Any): Boolean {
    val reader = readers[key]
    if (reader == null) readers[key] = me
    return reader == null || reader === me || plain(key) != null
  }

  class Reader(private val key: Any, private val me: Any) : RememberObserver {
    override fun onRemembered() {}
    override fun onForgotten() = leave()
    override fun onAbandoned() = leave()
    private fun leave() {
      if (readers[key] === me) readers.remove(key)
    }
  }

  fun scope(key: Any): FocusScope = scopes.getOrPut(key) { FocusScope(key) }

  fun publish(scope: FocusScope) {
    scopes[scope.key] = scope
    published[scope.key] = scope
    plainPublished[scope.key] = scope
    count = published.size
    if (dev.keliver.compose.internal.ModifierEventsVariant.v in 6..7 && readers[scope.key] == null) nobodyReads()
  }

  /** The fallback of [reads]: no widget is subscribed, so every component runs once more and one takes the manager. */
  @OptIn(dev.keliver.RedwoodCodegenApi::class)
  private fun nobodyReads() {
    dev.keliver.compose.StubEpoch.epoch++
  }

  /** spike/core-cost: how many managers are published, as one Int state. */
  var count by mutableIntStateOf(0)

  fun drop(scope: FocusScope) {
    scopes.remove(scope.key)
    published.remove(scope.key)
    plainPublished.remove(scope.key)
    count = published.size
  }

  fun reset() {
    scopes.clear()
    published.clear()
    plainPublished.clear()
    readers.clear()
  }

  /** A widget's claim to carry its composition's manager. */
  class Claim(private val scope: FocusScope) : RememberObserver {
    override fun onRemembered() {}
    override fun onForgotten() = leave()
    override fun onAbandoned() = leave()
    private fun leave() {
      if (scope.carrier === this) {
        scope.carrier = null
        scope.epoch++
        if (dev.keliver.compose.internal.ModifierEventsVariant.v in 6..7 && scope.users > 0) nobodyReads()
      }
    }
  }
}

/** One guest composition's focus manager: its proxy, and the widget that carries its wire. */
internal class FocusScope(val key: Any) {
  val proxy = FocusManagerProxy()

  /** The claim of the widget carrying the manager now (plain: set in composition, cleared when it leaves). */
  var carrier: FocusManagerHolder.Claim? = null
  var epoch: Int by mutableIntStateOf(0)
  var users = 0

  /** Said once for this composition: a host without `keliver.focus@1`. */
  var missingFeatureSaid = false
}

/** A problem with a focus command, said once per object (the report channel; a command has no caller to throw to). */
internal class FocusReports(private val what: String) {
  private var said = false

  fun say(message: String) {
    if (said) return
    said = true
    println("keliver: $what: $message")
  }
}
