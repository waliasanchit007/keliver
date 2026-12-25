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
import androidx.compose.runtime.withFrameNanos
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.remote.RemoteObjectWire
import dev.keliver.compose.remote.RemoteReport
import dev.keliver.widget.compose.LocalContentShown
import dev.keliver.widget.compose.LocalRootObjects
import dev.keliver.widget.compose.RootObjects
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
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

/** How long a restorable field stays still before the host reports it ([RemoteObjectWire.restore]). */
internal const val SETTLE_MILLIS = 300L

/**
 * Runs the guest's commands on the host's real [state], and reports the fields the guest observes
 * ([RemoteObjectWire.observed]). Each command runs once, by its sequence number, and is acknowledged
 * when the real member returns: with its result, with the message of what it threw (a failed `require`
 * is the guest's bug, not a host crash), or as cancelled (Compose cancelled it, an interrupted scroll).
 * A command the guest takes off the wire (the caller was cancelled) is cancelled here with its slot, and
 * a finished one is forgotten once the guest has taken it off. The observed fields are reported from a
 * `snapshotFlow`, so on change, and at most once a frame; the restorable ones only once still.
 */
@Composable
@RedwoodCodegenApi
@OptIn(dev.keliver.widget.KeliverFrameWidgetApi::class) // LocalContentShown: is a cached frame still over this content?
public fun <S> RemoteHost(wire: RemoteObjectWire, state: S, dispatcher: RemoteDispatcher<S>, report: (RemoteReport) -> Unit) {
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
          val result = dispatcher.invoke(state, command.member, command.args) { commandFailure = it }
          if (result == null) {
            RemoteReport(failed = mapOf(command.seq to (commandFailure ?: "unknown command ${command.member}: this host does not have it (a newer guest?)")))
          } else {
            RemoteReport(done = mapOf(command.seq to result))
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
  LaunchedEffect(observed) {
    snapshotFlow { readFields(state, dispatcher, observed) }
      .collect { if (it.isNotEmpty()) currentReport(RemoteReport(fields = it)) }
  }
  val restore = wire.restore
  if (restore.isNotEmpty()) {
    LaunchedEffect(restore) {
      // The first value is where the state starts: the guest knows it (its factory sent it). After that,
      // a trailing debounce: a drag or a fling reports once it has stopped, not on every frame.
      snapshotFlow { readFields(state, dispatcher, restore) }.drop(1).collectLatest {
        delay(SETTLE_MILLIS)
        currentReport(RemoteReport(settled = it))
      }
    }
  }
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
