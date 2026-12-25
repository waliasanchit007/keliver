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

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.withFrameNanos
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.remote.AskedAhead
import dev.keliver.compose.remote.RemoteObjectWire
import dev.keliver.compose.remote.RemoteReport
import dev.keliver.compose.remote.ScrollByMembers
import dev.keliver.widget.compose.LocalContentShown
import dev.keliver.widget.compose.LocalRootObjects
import dev.keliver.widget.compose.RootObjects
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.floatOrNull

// Remote objects on the host (MS4-43, G2; docs/COMPOSE_GENERIC_MECHANISMS.md section 1.2): the part
// written once. GeneratedRemote.kt writes, per state class, the dispatcher and the factory call; the
// renderer of a widget that takes the state (Generated.kt) calls the creator of that state's class
// (`GeneratedRemoteObjects.host<Class>`), so the widget draws with the very state the guest's commands run on.

/**
 * What the generator writes per state class: field reads and command calls by lock tag. A tag this
 * host does not know (a newer guest's) is `null`: the field is ignored, the command fails. A command
 * with an unsupported value can report its specific failure through `reportFailure`.
 *
 * Public behind [RedwoodCodegenApi] since SIZE_OPTIONS step 3: an optional group's generated host (`material3-pickers`,
 * `material3-overlays`) runs its own state classes on this runtime, as coil runs on core's applier.
 */
@RedwoodCodegenApi
public interface RemoteDispatcher<S> {
  public fun read(state: S, member: Int): JsonElement?
  public suspend fun invoke(state: S, member: Int, args: JsonObject, reportFailure: (String) -> Unit): JsonElement?

  /**
   * §45.9: a value that changes when [member] does, read from the state without building its wire form. The settled report
   * watches this, so a layout nobody reads is encoded once the state is still, not on every scrolled frame.
   */
  public fun changeKey(state: S, member: Int): Any? = read(state, member)

  /** MS4-51b slice 2a: whether the class has `perFrameFields` (the generator overrides it): only such a class registers for forms. */
  public val hasPerFrameMembers: Boolean get() = false

  /**
   * MS4-51b slice 2a (design §37.1): a per-frame member's value for a form the host evaluates each frame, read in the phase
   * that uses it (so a change re-places or re-draws without recomposing). The generator overrides it, typed, for the
   * group's `perFrameFields`; NaN for a member it does not know or that has no value yet.
   */
  public fun readFloat(state: S, member: Int): Float = try {
    (read(state, member) as? JsonPrimitive)?.takeIf { !it.isString }?.floatOrNull ?: Float.NaN
  } catch (e: IllegalStateException) {
    Float.NaN
  }
}

/**
 * A dispatcher whose commands need the content on show: focus, and the platform commands (the keyboard). Under a cached
 * frame, and in a release composed beneath the app on show at an update swap, the live tree is hidden and refuses focus,
 * so a command run then would be lost and still reported as done. [RemoteHost] holds such a command until
 * [LocalContentShown] is true, then runs it once and acknowledges it, oldest first.
 */
internal interface WaitsForShownContent

/**
 * One root's commands that wait for shown content, oldest first (main thread only). A command that comes while older ones are
 * still held runs after them: it may be another object's, on another widget, and run first it would lose to the older one.
 * A command whose channel moves to another widget while it waits keeps its place: it is held again there under the same
 * object id and sequence number.
 */
private class HeldCommands {
  /** Each held command's arrival number and its own token (a class of its own here would be a name in the library's API file). */
  val turns = mutableStateListOf<Pair<Int, Any>>()
  private val arrivals = HashMap<Pair<String, Int>, Int>()
  private var next = 0

  fun hold(id: String, seq: Int): Pair<Int, Any> {
    val turn = arrivals.getOrPut(id to seq) { next++ } to Any()
    val later = turns.indexOfFirst { it.first > turn.first }
    turns.add(if (later < 0) turns.size else later, turn)
    return turn
  }

  fun leave(turn: Pair<Int, Any>) {
    turns.remove(turn)
    if (turns.isEmpty()) arrivals.clear()
  }
}

private object HeldCommandsKey

/** Outside any root ([HostRemoteObjects.Default] is the same case). */
private val rootlessHeldCommands = HeldCommands()

/**
 * MS4-51b slice 2a (design §37.1): the remote objects a root's widgets have bound, by the guest's id, for the per-frame forms
 * that read their fields from widgets other than the one the state was passed to (a progress bar beside a swipe). An
 * observable map: a form whose lambda looks an id up before its state registers runs again when it does.
 */
internal class HostRemoteObjects {
  private class Entry(val cls: Int, val state: Any?, val dispatcher: RemoteDispatcher<Any?>)

  private val entries = mutableStateMapOf<String, Entry>()

  /** §45.9: the one real `ScrollState` per guest state id, and the places (tokens) that carry its report element. */
  internal val scrollStates = mutableStateMapOf<Int, SharedScrollState>()
  internal val scrollReporters = mutableStateMapOf<Int, SnapshotStateList<Any>>()

  /** Registers [state] for guest id [id] (class tag [cls]); returns its removal, which removes only this entry. */
  internal fun <S> register(id: String, cls: Int, state: S, dispatcher: RemoteDispatcher<S>): () -> Unit {
    @Suppress("UNCHECKED_CAST")
    val e = Entry(cls, state, dispatcher as RemoteDispatcher<Any?>)
    entries[id] = e
    return { if (entries[id] === e) entries.remove(id) }
  }

  /** [member] of the state registered as [id], if it is of class [cls]; NaN otherwise (a snapshot read: call it in the phase). */
  internal fun readFloat(id: String, cls: Int, member: Int): Float {
    val e = entries[id]?.takeIf { it.cls == cls } ?: return Float.NaN
    return e.dispatcher.readFloat(e.state, member)
  }

  companion object {
    /** Where a widget outside any root (no [RootObjects]: a host that renders widgets without `ComposeWidgetChildren`) registers. */
    val Default: HostRemoteObjects = HostRemoteObjects()
  }
}

private object HostRemoteObjectsKey

/**
 * The registry of the root being rendered: one per root, kept in the root's [RootObjects] (provided by `ComposeWidgetChildren.Render`
 * in production and by `ScopedChildren.Render` for a core-only root), so a widget, its slots and its lazy items all see the same one
 * and two roots (two guests, whose ids are `r1` in each) never share one. Outside any root: [HostRemoteObjects.Default], which
 * both the registering widget and the reading form then use. An id the root's registry does not have is not looked up elsewhere.
 */
@Composable
internal fun currentHostRemoteObjects(): HostRemoteObjects =
  LocalRootObjects.current?.getOrPut(HostRemoteObjectsKey) { HostRemoteObjects() } ?: HostRemoteObjects.Default

/** The reader a form uses: this root's registry. */
@Composable
internal fun hostRemoteReader(): (id: String, cls: Int, member: Int) -> Float {
  val registry = currentHostRemoteObjects()
  return remember(registry) { registry::readFloat }
}

/**
 * MS4-18 remainder (design §32): the real states a widget hands down its slots, by the guest's id. A composable member of an object
 * (`PullToRefreshDefaults.Indicator`) takes the guest's state as a parameter, but it draws with the state of the widget it is a
 * child of (`PullToRefreshBox`), which is the one the guest's commands run on: a second real state made for it would not follow the
 * gesture. A local, not a registry: ids are the guest's (two guests in one process both have an `r1`), the nesting is the scope.
 */
private val LocalHostedStates = compositionLocalOf<Map<String, Any>> { emptyMap() }

@Composable
internal fun ProvideHostedState(id: String, state: Any, content: @Composable () -> Unit) {
  CompositionLocalProvider(LocalHostedStates provides (LocalHostedStates.current + (id to state)), content)
}

/** The real state a widget around this one handed down for [wire], or null. */
@Composable
internal fun hostedState(wire: RemoteObjectWire): Any? = LocalHostedStates.current[wire.id]

/** Tests only: told the real state of each bound remote object, by the guest's id. */
internal var remoteStateProbe: ((id: String, state: Any?) -> Unit)? = null

/**
 * How long a restorable field stays still before the host reports it ([RemoteObjectWire.restore]), and how far apart the reports of a
 * running scroll are; the end of a scroll reports at once.
 */
internal const val SETTLE_MILLIS = 300L

/**
 * Runs the guest's commands on the host's real [state], and reports the fields the guest observes
 * ([RemoteObjectWire.observed]). Each command runs once, by its sequence number, and is acknowledged
 * when the real member returns: with its result, with the message of what it threw (a failed `require`
 * is the guest's bug, not a host crash), or as cancelled (Compose cancelled it, an interrupted scroll).
 * A command the guest takes off the wire (the caller was cancelled) is cancelled here with its slot, and
 * a finished one is forgotten once the guest has taken it off. The observed fields are reported from a
 * `snapshotFlow`, so on change, and at most once a frame; the restorable ones once still, and every [SETTLE_MILLIS] of a scroll.
 */
@Composable
@RedwoodCodegenApi
public fun <S> RemoteHost(wire: RemoteObjectWire, state: S, dispatcher: RemoteDispatcher<S>, report: (RemoteReport) -> Unit) {
  RemoteHostReporting(wire, state, dispatcher, reportStart = false, report = report)
}

/**
 * A state factory's `(E) -> Boolean` argument (`confirmValueChange`) on the host: it answers at once with what the guest said ahead
 * ([AskedAhead], design §56), yes for an entry the guest did not name, and tells the guest when it used an answer the guest wants to
 * know of. One lambda for the life of [wire]'s state: Compose makes a new state for a new one.
 */
@Composable
@RedwoodCodegenApi
public fun <E : Enum<E>> rememberAskedAhead(wire: RemoteObjectWire, argument: String, report: (RemoteReport) -> Unit): (E) -> Boolean {
  val answers = rememberUpdatedState(wire.init[argument] as? JsonObject)
  val currentReport = rememberUpdatedState(report)
  return remember {
    { entry ->
      val name = JsonPrimitive(entry.name)
      fun names(key: String) = (answers.value?.get(key) as? JsonArray).orEmpty()
      if (name in names(AskedAhead.TELL)) currentReport.value(RemoteReport(fields = mapOf(AskedAhead.field(entry) to name)))
      name !in names(AskedAhead.NO)
    }
  }
}

/** [RemoteHost]; [reportStart] also sends the first settled values (a list, whose guest does not know its layout). */
@Composable
@OptIn(dev.keliver.widget.KeliverFrameWidgetApi::class) // LocalContentShown: is a cached frame still over this content?
internal fun <S> RemoteHostReporting(
  wire: RemoteObjectWire,
  state: S,
  dispatcher: RemoteDispatcher<S>,
  reportStart: Boolean,
  report: (RemoteReport) -> Unit,
  /** Members whose JSON is compared by this instead of its whole value: a change the key does not see is not reported. */
  compareBy: (member: Int, value: JsonElement, observed: List<Int>) -> Any = { _, v, _ -> v },
) {
  val currentReport by rememberUpdatedState(report)
  SideEffect { remoteStateProbe?.invoke(wire.id, state) }
  // MS4-51b slice 2a: the per-frame forms of this root find the real state by the guest's id. Only a class with per-frame
  // members registers (a focus requester's id can be shared by several widgets, and nothing would read it).
  if (dispatcher.hasPerFrameMembers) {
    val registry = currentHostRemoteObjects()
    DisposableEffect(registry, wire.id, wire.type, state, dispatcher) {
      val unregister = registry.register(wire.id, wire.type, state, dispatcher)
      onDispose(unregister)
    }
  }
  // Read only for a dispatcher that waits, so no other state's widget recomposes when a cached frame goes.
  val shown by rememberUpdatedState(dispatcher !is WaitsForShownContent || LocalContentShown.current)
  val held = LocalRootObjects.current?.getOrPut(HeldCommandsKey) { HeldCommands() } ?: rootlessHeldCommands
  val started = remember { mutableSetOf<Int>() }
  started.retainAll(wire.commands.mapTo(HashSet()) { it.seq })
  for (command in wire.commands) {
    key(command.seq) {
      LaunchedEffect(Unit) {
        // Held, not dropped: a command the guest takes back while it waits is cancelled here with its slot.
        if (dispatcher is WaitsForShownContent && (!shown || held.turns.isNotEmpty())) {
          val turn = held.hold(wire.id, command.seq)
          try {
            snapshotFlow { shown }.first { it }
            withFrameNanos { } // the frame that showed the content is applied: its focus rules are gone
            snapshotFlow { held.turns.firstOrNull() === turn }.first { it }
          } finally {
            held.leave(turn) // nothing suspends between here and the call: the next one cannot get in first
          }
        }
        if (!started.add(command.seq)) return@LaunchedEffect
        // A channel's command may have run on the widget that carried it before (design §45.8): acknowledge, never re-run.
        val once = dispatcher is OncePerChannel
        if (once && !ChannelLedger.claim(wire.id, command.seq)) {
          currentReport(ChannelLedger.outcome(wire.id, command.seq))
          return@LaunchedEffect
        }
        val outcome = try {
          var commandFailure: String? = null
          // §45.9: `scrollBy` is the host's own, on any state that scrolls.
          val result = if (command.member == ScrollByMembers.SCROLL_BY || command.member == ScrollByMembers.ANIMATE_SCROLL_BY) {
            scrollByCommand(state, command.member, command.args)
          } else {
            dispatcher.invoke(state, command.member, command.args) { commandFailure = it }
          }
          if (result == null) {
            RemoteReport(failed = mapOf(command.seq to (commandFailure ?: "unknown command ${command.member}: this host does not have it (a newer guest?)")))
          } else {
            // A list's caller reads where the list is as soon as the call returns, as in Compose: the values come with the answer.
            val now = if (reportStart) readFields(state, dispatcher, (wire.observed + wire.restore).distinct()) else emptyMap()
            RemoteReport(fields = now, done = mapOf(command.seq to result))
          }
        } catch (e: CancellationException) {
          // The guest took the command off the wire (this coroutine is cancelled): nobody waits. Otherwise
          // Compose cancelled the call itself (an interrupted scroll): the guest's caller is cancelled too.
          if (!isActive) throw e
          RemoteReport(cancelled = listOf(command.seq))
        } catch (e: Exception) {
          RemoteReport(failed = mapOf(command.seq to (e.message ?: e.toString())))
        }
        if (once) ChannelLedger.finished(wire.id, command.seq, outcome)
        currentReport(outcome)
      }
    }
  }
  val observed = wire.observed
  val currentObserved by rememberUpdatedState(observed)
  val thresholds = wire.thresholds
  val currentCompare by rememberUpdatedState(compareBy)
  LaunchedEffect(observed, thresholds) {
    snapshotFlow { readFields(state, dispatcher, observed) }
      // Only a change a reader can tell: a thresholded field by which side of each threshold it is on.
      .distinctUntilChangedBy { fields ->
        fields.mapValues { (tag, v) -> thresholds[tag]?.let { sides(v, it) } ?: currentCompare(tag, v, observed) }
      }
      .collect { if (it.isNotEmpty()) currentReport(RemoteReport(fields = it)) }
  }
  val restore = wire.restore
  if (restore.isNotEmpty()) {
    LaunchedEffect(restore) {
      // The first value is where the state starts: the guest knows it (its factory sent it). After that,
      // a trailing debounce: a change reports once the state is still, not on every frame.
      // [reportStart] (a list): the first value too, the guest does not know what a list's layout is before it.
      // A list's first report is a frame later (its layout is done by then), not a settle later: a first read in an event
      // handler sees the values from the start.
      // The end of a scroll is no guess: the values go out at once, so a click right after it reads where the scroll stopped.
      // While a scroll runs they go out every [SETTLE_MILLIS] too: a state that leaves the screen in the middle of a scroll never
      // comes to rest here, and the next host state starts where the guest last heard it was.
      val scrollable = state as? ScrollableState
      fun keys(): List<Any?> = restore.map { changeKey(state, dispatcher, it) }
      var started = false
      var wasScrolling = false
      var sent: List<Any?>? = null
      if (scrollable != null) {
        launch {
          // Nothing waits here while nothing scrolls.
          snapshotFlow { scrollable.isScrollInProgress }.collectLatest { scrolling ->
            while (scrolling) {
              delay(SETTLE_MILLIS)
              val now = keys()
              // A finger that holds still sends nothing.
              if (now == sent) continue
              sent = now
              currentReport(RemoteReport(settled = onTheWay(readFields(state, dispatcher, restore), currentObserved, currentCompare)))
            }
          }
        }
      }
      snapshotFlow { keys() to (scrollable?.isScrollInProgress == true) }
        .drop(if (reportStart) 0 else 1)
        .collectLatest { (_, scrolling) ->
          val stopped = wasScrolling && !scrolling
          wasScrolling = scrolling
          if (reportStart && !started) {
            withFrameNanos { }
          } else if (scrolling) {
            return@collectLatest
          } else if (!stopped) {
            delay(SETTLE_MILLIS)
          }
          started = true
          sent = keys()
          currentReport(RemoteReport(settled = readFields(state, dispatcher, restore)))
        }
    }
  }
}

/**
 * What a report in the middle of a scroll carries of [values]: not a member a composition reads only in part (a layout whose items'
 * offsets nothing reads). Its reader is told when that part changes, and this report would recompose it for nothing.
 */
private fun onTheWay(
  values: Map<Int, JsonElement>,
  observed: List<Int>,
  compareBy: (member: Int, value: JsonElement, observed: List<Int>) -> Any,
): Map<Int, JsonElement> = values.filter { (tag, v) -> tag !in observed || compareBy(tag, v, observed) == v }

/** Which side of each threshold [value] is on; a value that is not a number is compared whole. */
private fun sides(value: JsonElement, thresholds: List<Float>): Any {
  val v = (value as? JsonPrimitive)?.floatOrNull ?: return value
  return thresholds.map {
    if (v < it) {
      -1
    } else if (v > it) {
      1
    } else {
      0
    }
  }
}

private fun <S> changeKey(state: S, dispatcher: RemoteDispatcher<S>, tag: Int): Any? = try {
  dispatcher.changeKey(state, tag)
} catch (e: CancellationException) {
  throw e
} catch (e: Exception) {
  null
}

private fun <S> readFields(state: S, dispatcher: RemoteDispatcher<S>, tags: List<Int>): Map<Int, JsonElement> {
  val out = LinkedHashMap<Int, JsonElement>()
  for (tag in tags) {
    val value = try {
      dispatcher.read(state, tag)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      null
    }
    if (value != null) out[tag] = value
  }
  return out
}
