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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import dev.keliver.SupersedableEventArg
import dev.keliver.compose.animation.core.AnimationMismatches
import dev.keliver.compose.perframe.MovingValue
import dev.keliver.compose.perframe.PerFrameProbes
import dev.keliver.compose.perframe.RemoteRead
import dev.keliver.compose.wire.WireDepth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonIgnoreUnknownKeys
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.floatOrNull

/*
 * Remote objects (MS4-43, G2; docs/COMPOSE_GENERIC_MECHANISMS.md section 1.2): a host-owned state
 * class (`PagerState`) has a generated guest proxy and a generated host dispatcher. The runtime they
 * share is here, written once. Members cross by their lock tag (`remotes` in the group's lock), never
 * by name: a field or command is an Int on the wire.
 */

/**
 * One command the guest sent and the host has not acknowledged yet: [seq] is the guest's sequence
 * number (the host runs each once), [member] the command's lock tag, [args] its arguments by
 * parameter name, in each type's wire form.
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
@JsonIgnoreUnknownKeys // Whatever Json reads it: a released app cannot be patched, and a later line may add a key.
@dev.keliver.compose.wire.KeliverGeneratedApi
public data class RemoteCommand(
  val seq: Int,
  val member: Int,
  val args: JsonObject,
) {
  init {
    // No codec reads it (a plain @Serializable class), so the depth every wire value keeps (WireDepth) is checked here, when it
    // is decoded: comparing it, and a spec in it, take a call per level. Only a faulty guest sends more; the decoding throws.
    require(WireDepth.isWithin(args)) { "a remote command's arguments nested deeper than ${WireDepth.MAX} levels" }
  }
}

/**
 * What the guest sends the host as its widget's property (the state's binding):
 * - [id]: the guest's name for this object;
 * - [type]: the class's lock tag, which tells the host which factory and dispatcher to use;
 * - [init]: the factory's arguments (and the current value of each lambda it takes, which the
 *   guest samples) by parameter name; a restorable argument carries the position the guest last knew;
 * - [observed]: the tags of the fields the guest has read, each from its first read; only these are
 *   reported back, as they change;
 * - [commands]: the commands not yet acknowledged; a command that leaves this list while it runs is
 *   cancelled on the host;
 * - [restore]: the tags of the fields the guest saves for process death. The host reports these once
 *   the state has been still ([RemoteReport.settled]) and a few times a second while it scrolls, not on every frame.
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
@JsonIgnoreUnknownKeys
public data class RemoteObjectWire(
  val id: String,
  val type: Int,
  val init: JsonObject,
  val observed: List<Int>,
  val commands: List<RemoteCommand>,
  val restore: List<Int> = emptyList(),
  /**
   * For an observed numeric field: report it only when it crosses one of these values (the side of each, `<`, `=` or `>`,
   * changes), not every frame it moves. A field with none is reported on every change. The settled report is not filtered.
   * A host that does not know this key, and a guest with no use for it, leave it out. No guest sets it yet.
   */
  val thresholds: Map<Int, List<Float>> = emptyMap(),
) {
  init {
    // As RemoteCommand's arguments: the host compares this value (a remember key) on every change.
    require(WireDepth.isWithin(init)) { "a remote object's init nested deeper than ${WireDepth.MAX} levels" }
  }
}

/**
 * What the host sends back as the widget's event: the new values of [fields] (by the field's tag), the
 * commands it finished with each result (`JsonNull` for `Unit`) in [done], the commands that threw in
 * [failed] (the message), and the commands Compose cancelled (an interrupted scroll) in [cancelled].
 * [settled] carries the restorable fields' values after the state has been still, and now and then while it scrolls.
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
@JsonIgnoreUnknownKeys
public data class RemoteReport(
  val fields: Map<Int, JsonElement> = emptyMap(),
  val done: Map<Int, JsonElement> = emptyMap(),
  val failed: Map<Int, String> = emptyMap(),
  val cancelled: List<Int> = emptyList(),
  val settled: Map<Int, JsonElement> = emptyMap(),
) : SupersedableEventArg {
  /**
   * The settled values are a kind of their own: carried on in a later report of the per-frame fields, they would arrive after a
   * viewport event that is newer than they are.
   */
  override val supersedeKind: Any? get() = if (settled.isEmpty()) null else "settled"

  /**
   * A report of values only (`fields`, `settled`) replaces an undelivered one (a slow guest gets the newest values, not a
   * backlog); one that acknowledges a command (`done`, `failed`, `cancelled`) is never replaced and never replaces.
   */
  override fun superseding(older: Any): Any? {
    if (older !is RemoteReport || acknowledges() || older.acknowledges()) return null
    // A newer field value beats an older settled one of the same field: `settled` is applied after `fields`.
    return RemoteReport(fields = older.fields + fields, settled = (older.settled - fields.keys) + settled)
  }

  private fun acknowledges(): Boolean = done.isNotEmpty() || failed.isNotEmpty() || cancelled.isNotEmpty()
}

/**
 * MS4-51b slice 2a (design §37.1): a remote member that is a per-frame input, as the group config lists it and the lock
 * records it: [name] for messages (`SwipeToDismissBoxState.progress`), the field's domain ([domainStart]..[domainEnd]: a
 * probe never leaves it) and its usual range ([usualStart]..[usualEnd]: the probe ladder's dense part).
 */
public class PerFrameField(
  public val name: String,
  public val domainStart: Float,
  public val domainEnd: Float,
  public val usualStart: Float,
  public val usualEnd: Float,
) {
  init {
    require(domainStart < domainEnd && usualStart < usualEnd && usualStart >= domainStart && usualEnd <= domainEnd) {
      "$name: a per-frame field's usual range $usualStart..$usualEnd must lie inside its domain $domainStart..$domainEnd"
    }
  }
}

/** A command that threw on the host (a failed `require`, an argument the host cannot read), or that could not be sent. */
public class RemoteCommandException(message: String) : RuntimeException(message)

/**
 * The guest's handle on one host-owned object. Generated proxies read fields and issue commands
 * through it; the host's [RemoteReport] updates the fields and completes the commands.
 *
 * - A field is observed from its first read: [wire] lists it once [bind]'s effect has recorded it, and
 *   the host reports it when it changes (from a `snapshotFlow`, so at most once a frame). A first read
 *   writes no Compose state, so it may run inside `snapshotFlow` (a read-only snapshot).
 * - A command stays in [wire] until the host acknowledges it; a suspend member returns then, throws
 *   [RemoteCommandException] if the host's call threw, and [CancellationException] if it was cancelled.
 *   Cancelling the caller removes the command from [wire], which cancels it on the host.
 * - [wire] reads Compose state (the observed set, the pending commands, [init]), so the binding
 *   that reads it recomposes, and re-sends the property, when any of them changes.
 * - Without a widget bound ([bind] composed) a command cannot reach any host state: it fails at once
 *   with a message saying so, where it would otherwise wait for ever (an object made with `waitsForWidget` waits, as Compose's does).
 * - One proxy is one real state on the host, however many widgets take it (a drawer and its sheet, a
 *   dial that replaces the time's fields, two pagers): one of them runs the commands and reports, and
 *   the next takes over when it leaves (design §32.1). `LazyListState` alone is not shared: two lists
 *   that show one at the same time each scroll their own, and the log says so once.
 * - A call pending when its widget leaves composition ([bind] forgotten) keeps waiting, on the wire,
 *   until a widget binds this object again (as in Compose, where a scroll waits for layout); cancel the
 *   caller to stop it.
 */
@dev.keliver.compose.wire.KeliverGeneratedApi
public class RemoteObject(
  public val id: String,
  public val type: Int,
  /** The class's name, for messages. */
  public val name: String = "state",
  /** The tags of the restorable fields ([RemoteObjectWire.restore]). */
  private val restore: List<Int> = emptyList(),
  /**
   * The tags observed from the object's creation, not from their first read (none by default: a pager
   * nobody reads is not reported per frame, only settled). For a field that changes in small steps the
   * user makes (`TextFieldState.text`): a screen that first reads it in an event handler
   * (`submit(textState.text)`) sees what was typed, not the seed. A restorable field read first in a
   * handler sees the host's settled value (the host reports it once the state has been still, and that
   * report also sets the field), so `onClick = { next(state.currentPage + 1) }` is right once a scroll ends.
   */
  observeAtStart: List<Int> = emptyList(),
  /**
   * A command sent while no widget is bound waits on the wire for one instead of failing: Compose's own behaviour for a state a
   * screen makes with its public constructor (`SnackbarHostState()` in a state holder: `showSnackbar` before the first `SnackbarHost`
   * is composed shows its message there).
   */
  private val waitsForWidget: Boolean = false,
  private val init: RemoteObject.() -> JsonObject = { JsonObject(emptyMap()) },
) {
  // One state per field, so a report of one field invalidates only its readers. A state is made by the first value of its field
  // (never by a read, which may run in a read-only snapshot); a reader of a field with none yet watches [added].
  private val fields = HashMap<Int, MutableState<JsonElement?>>()
  private var added by mutableIntStateOf(0)

  private fun fieldValue(member: Int): JsonElement? {
    val state = fields[member]
    if (state != null) return state.value
    added
    return null
  }

  private fun setField(member: Int, value: JsonElement?) {
    val state = fields[member]
    if (state != null) {
      state.value = value
    } else if (value != null) {
      fields[member] = mutableStateOf<JsonElement?>(value)
      added++
    }
  }

  // What the field's first read recorded (plain, so a read can run in a read-only snapshot), and what has
  // been moved to [observed] by the binding's effect. A field is in [seen] only once it is in [observed].
  private val seen = HashSet<Int>(observeAtStart)
  private val queued = LinkedHashSet<Int>()
  private val signal = Channel<Unit>(Channel.CONFLATED)
  private val observed = mutableStateListOf<Int>().apply { addAll(observeAtStart.distinct()) }

  /** The guest's key for an item index, set by a lazy layout's window: the keys of the layout info the host reports (§45.9). */
  public var itemKeyOf: (Int) -> Any = { it }

  private val decoded = HashMap<Int, Pair<JsonElement?, Any>>()

  /** [read] of [member] decoded by [decode], once per report: every read of one report is the same object. */
  public fun <T : Any> decode(member: Int, decode: (JsonElement?, RemoteObject) -> T): T {
    val json = read(member)
    val last = decoded[member]
    @Suppress("UNCHECKED_CAST")
    if (last != null && last.first === json) return last.second as T
    return decode(json, this).also { decoded[member] = json to it }
  }

  private val thresholds = mutableStateMapOf<Int, List<Float>>()

  /** [RemoteObjectWire.thresholds] of [member]: empty removes them. Nothing calls this automatically. */
  public fun threshold(member: Int, values: List<Float>) {
    if (values.isEmpty()) thresholds.remove(member) else thresholds[member] = values
  }

  private val pending = mutableStateListOf<RemoteCommand>()
  private val waiting = HashMap<Int, CompletableDeferred<JsonElement>>()
  private val seeds = HashMap<Int, JsonElement>()
  private val settled = HashMap<Int, JsonElement>()
  private var bound = 0
  private val whenGone = LinkedHashMap<Int, (JsonElement) -> JsonElement>()

  /**
   * What [member] says once no widget shows this object: [change] of the last value reported. The host object is gone with its
   * widget and reports nothing more, so a scroll it was in the middle of would otherwise read as running until the next showing.
   */
  public fun whenGone(member: Int, change: (JsonElement) -> JsonElement) {
    whenGone[member] = change
  }

  /** Called when a second widget shows this object while the first still does: for the class whose host halves are not shared. */
  internal var secondWidget: (() -> Unit)? = null

  private fun unbound() {
    bound--
    if (bound > 0) return
    for ((member, change) in whenGone) {
      val last = peek(member) ?: continue
      val now = change(last)
      if (now != last) preset(member, now)
    }
  }

  /** The value a field has before the host's first report of it (its factory argument, or the restored one). */
  public fun seed(member: Int, value: JsonElement) {
    seeds[member] = value
  }

  private val perFrameFields = HashMap<Int, PerFrameField>()

  /**
   * For each of them a state that never changes, read wherever the field is: it tells a drawing's recording that a derived value it reads
   * follows the field ([dev.keliver.compose.perframe.ProbeRun.observed]).
   */
  private val perFrameReads = HashMap<Int, MutableState<Unit>>()

  /**
   * MS4-51b slice 2a (design §37.1): [member] is a per-frame input (the group config's `perFrameFields`, lock-tracked): a
   * per-frame lambda that reads it is probed over it, and the host evaluates the form against its own state each frame.
   * The generated factory calls this.
   */
  public fun perFrame(member: Int, field: PerFrameField) {
    perFrameFields[member] = field
    perFrameReads[member] = mutableStateOf(Unit, MovingValue(RemoteRead(this, member, field)))
  }

  /**
   * The host's last report of [member] (before the first: its [seed], or null). Observes it from now
   * on, once the binding's effect has recorded it: this writes no Compose state.
   *
   * Inside a per-frame probe (MS4-51b, design §37.1) a per-frame member goes to the probe instead: it is neither observed
   * nor read as snapshot state, so the guest is never told the field each frame. Any other member is an ordinary read (a
   * constant of the form, re-probed when the host reports a change).
   */
  @OptIn(dev.keliver.compose.wire.KeliverGeneratedApi::class)
  public fun read(member: Int): JsonElement? {
    perFrameReads[member]?.value
    val probe = PerFrameProbes.current?.takeUnless { it.remoteLive || it.behind != null }
    if (probe != null) {
      val field = perFrameFields[member]
      if (field != null) return probe.readRemote(this, member, field) { peek(member) }
    } else {
      // MS4-51b remainder (design §37.3): a per-frame field read anywhere but a per-frame lambda is an ordinary observed read,
      // so from now on the host reports it to the guest on every change, each frame while it moves: the cost the per-frame
      // binding exists to avoid. Said once per field (the sink drops a message it already sent).
      perFrameFields[member]?.let { f ->
        AnimationMismatches.report(
          "Keliver: `${f.name}` is read outside a per-frame lambda, so the host now reports it to the guest on every change, " +
            "each frame while it moves (and the guest recomposes whatever reads it). Read it inside the lambda that follows it " +
            "(`progress = { state.progress }`, `Modifier.offset { … }`), where the host evaluates it each frame and nothing " +
            "crosses; keep a read in an event handler only when it must run once.",
        )
      }
    }
    // A real read ends a quiet observation: from now on a change of this field alone is reported.
    if (quiet.remove(member)) signal.trySend(Unit)
    if (member !in seen && queued.add(member)) signal.trySend(Unit)
    return fieldValue(member) ?: seeds[member]
  }

  private val quiet = HashSet<Int>()
  private var publishedQuiet by mutableStateOf(emptySet<Int>())

  /**
   * Observes [member] (a numeric field) without asking for its changes: the host sends its value with the reports of other fields
   * that change, so a pair read together is never torn, and a change of [member] alone costs nothing. A [read] of [member]
   * ends this. It writes no Compose state.
   */
  public fun observeAlong(member: Int) {
    if (member in seen || member in queued) return
    quiet += member
    queued.add(member)
    signal.trySend(Unit)
  }

  /**
   * MS4-47 remainder (design §41.4): a hand-written remote object whose per-frame member is NOT a field of [fields] (an
   * `AnchoredDraggableState`'s offset, kept in guest state and set by the modifier's events) reads it through this. Inside a
   * per-frame probe: the probe's value for [member] (as [read] answers it); with no probe running: null, and nothing is observed
   * or reported, so the caller reads its own copy. The newest value known at discovery is what [preset] last stored.
   */
  @OptIn(dev.keliver.compose.wire.KeliverGeneratedApi::class)
  public fun probedFloat(member: Int): Float? {
    perFrameReads[member]?.value
    val probe = PerFrameProbes.current?.takeUnless { it.remoteLive || it.behind != null } ?: return null
    val field = perFrameFields[member] ?: return null
    return (probe.readRemote(this, member, field) { peek(member) } as JsonPrimitive).floatOrNull
  }

  /**
   * U64 (17), design §41.4: the guest has read [member] of an object whose fields are not [fields] (an `AnchoredDraggableState`'s offset
   * and velocity, kept in guest state). Records it as [read] does, through the read signal: it writes no Compose state, so it may run
   * during a composition, and the binding's effect moves it to [RemoteObjectWire.observed] on the next frame. Not for a read inside a
   * per-frame probe (the host evaluates those; see [probedFloat]).
   */
  public fun observe(member: Int) {
    if (member !in seen && queued.add(member)) signal.trySend(Unit)
  }

  /** Whether [member] is observed, or will be at the next flush (tests: a probe never observes a per-frame member). */
  internal fun observes(member: Int): Boolean = member in seen || member in queued

  /** The newest value known of [member], without observing it: the last settled or reported one, else its seed. */
  public fun peek(member: Int): JsonElement? =
    Snapshot.withoutReadObservation { settled[member] ?: fieldValue(member) ?: seeds[member] }

  /** Drops the value kept of [member] if nothing observes it: a newer source (a list's viewport event) has replaced it. */
  public fun forgetUnobserved(member: Int) {
    if (member in seen || member in queued) return
    setField(member, null)
    settled.remove(member)
  }

  /** A setter: the new value is read back at once, and the host's field is set by [member]'s command (not awaited). */
  public fun assign(field: Int, value: JsonElement, setter: Int, args: JsonObject) {
    send(setter, args)
    preset(field, value)
  }

  /**
   * Reads back [value] for [field] at once, before the host's report (a command that changes several
   * fields: [assign] for one, this for the others). A restorable field's newest value is the one just
   * set, not the older settled one the saver would otherwise save.
   */
  public fun preset(field: Int, value: JsonElement) {
    setField(field, value)
    if (field in restore) settled[field] = value
  }

  /** A command the guest awaits: returns the host's result when the host's call returned. */
  public suspend fun call(member: Int, args: JsonObject): JsonElement {
    val d = CompletableDeferred<JsonElement>()
    val s = enqueue(member, args, gateSource?.invoke())
    waiting[s] = d
    try {
      return d.await()
    } catch (e: CancellationException) {
      // The caller was cancelled, or the host cancelled the command: either way it leaves the wire.
      waiting.remove(s)
      pending.removeAll { it.seq == s }
      throw e
    }
  }

  /**
   * Takes every command not yet acknowledged off the wire (the host cancels one it is running), and
   * cancels the callers waiting for them. For an object whose commands must not outlive the widget they
   * were meant for (MS4-44: a focus request whose target left composition would otherwise run when the
   * object is bound again, and take the focus then).
   */
  public fun cancelPending() {
    if (pending.isEmpty()) return
    val seqs = pending.map { it.seq }
    pending.clear()
    gates.clear()
    for (s in seqs) waiting.remove(s)?.cancel(CancellationException("$name: the widget it was sent to left composition"))
  }

  private var targets = 0

  /** A widget that this object's commands are meant for is composed (one object may have several: [targetLeft]). */
  public fun targetEntered() {
    targets++
  }

  /**
   * One such widget left composition: when it was the last, [cancelPending] runs (a command still has
   * another target while one remains, so it is kept).
   */
  public fun targetLeft() {
    if (targets > 0) targets--
    if (targets == 0) cancelPending()
  }

  /** Whether a widget that takes this object is composed (MS4-17: a state edited while its field is hidden has no host state to command). */
  public val isBound: Boolean get() = bound > 0

  private var boundSignal: CompletableDeferred<Unit>? = null

  /**
   * Returns once a widget composes this object, at once if one does: what a call that Compose would suspend until the state is
   * laid out (`scrollBy` on a state nothing shows yet) waits for. Cancel the caller to stop waiting.
   */
  public suspend fun awaitBound() {
    while (bound == 0) {
      (boundSignal ?: CompletableDeferred<Unit>().also { boundSignal = it }).await()
    }
  }

  /** A command the guest does not await. */
  public fun send(member: Int, args: JsonObject) {
    enqueue(member, args, gateSource?.invoke())
  }

  /** [send], held until [gate] is open and dropped once it is dead (null: sent at once). */
  public fun send(member: Int, args: JsonObject, gate: CommandGate?) {
    enqueue(member, args, gate)
  }

  /**
   * How many commands may wait while no widget carries this object (0, the default: a command then fails at once).
   * For a guest composition's channels (`LocalFocusManager`, the platform locals), whose carrier is chosen one
   * recomposition after the first screen asks: a command sent from a `LaunchedEffect` in that frame waits for it, in
   * order. Beyond the limit a command is refused.
   */
  public var queueLimit: Int = 0

  /** The gate of a command sent with no gate of its own: the screen the target widget is on (a `FocusRequester`'s). */
  public var gateSource: (() -> CommandGate?)? = null

  /** Names the member of a failed command in messages. */
  public var memberNames: ((Int) -> String)? = null

  /** Told after a report or a purge leaves no command pending. */
  public var onDrained: (() -> Unit)? = null

  /** Whether a command is waiting or unacknowledged. */
  public val hasPending: Boolean get() = Snapshot.withoutReadObservation { pending.isNotEmpty() }

  /** The member of the unacknowledged command [commandSeq], or null. */
  public fun memberOf(commandSeq: Int): Int? = Snapshot.withoutReadObservation { pending.firstOrNull { it.seq == commandSeq }?.member }

  private val gates = HashMap<Int, CommandGate>()

  /** Takes a held command whose screen is gone off [pending] (a state write: never from [wire]). */
  public fun purgeDead() {
    if (gates.isEmpty()) return
    val dead = gates.filterValues { Snapshot.withoutReadObservation { it.isDead } }.keys.toList()
    for (s in dead) {
      gates.remove(s)
      pending.removeAll { it.seq == s }
      waiting.remove(s)?.cancel(CancellationException("$name: the screen was left before it was shown"))
    }
  }

  private fun onWire(command: RemoteCommand): Boolean {
    val gate = gates[command.seq] ?: return true
    if (gate.isDead || !gate.isOpen) return false
    // Sent once it is on the wire: a later hide does not take it back.
    gates.remove(command.seq)
    return true
  }

  private fun enqueue(member: Int, args: JsonObject, gate: CommandGate?): Int {
    purgeDead()
    // Commands held for a screen that is not seen have a bound of their own, so a hidden screen cannot fill the visible one's.
    val held = gate != null && !Snapshot.withoutReadObservation { gate.isOpen }
    if (queueLimit > 0) {
      val waitingForGate = Snapshot.withoutReadObservation { gates.values.count { !it.isOpen } }
      val count = if (held) waitingForGate else Snapshot.withoutReadObservation { pending.size } - waitingForGate
      if (count >= queueLimit) {
        val why = if (held) "screens not on show" else "a widget"
        throw RemoteCommandException("$name: $queueLimit commands are already waiting for $why; this one is dropped")
      }
    }
    if (bound == 0 && queueLimit == 0 && !waitsForWidget) {
      throw RemoteCommandException(
        "$name is not bound to a widget in this host: a state works through the widget it is passed to " +
          "(pass it to the composable that takes it, and call it from there or after it). " +
          "This release has no widget for it yet, or the screen has not composed it.",
      )
    }
    val s = ++commands
    if (held) gates[s] = gate!!
    pending += RemoteCommand(s, member, args)
    return s
  }

  /**
   * The binding: composes with the widget that takes this object, and returns the property the widget
   * sends. Records the fields the guest has read (outside the read), and counts the object as bound.
   */
  @Composable
  public fun bind(): RemoteObjectWire {
    remember(this) { Binding() }
    LaunchedEffect(this) {
      boundSignal?.complete(Unit)
      boundSignal = null
      flush()
      // A read signals from wherever it ran (a composition, a `snapshotFlow`'s read-only snapshot); the
      // fields are recorded on the next frame, never inside the read, even if a dispatcher resumes this
      // loop at once.
      for (u in signal) {
        withFrameNanos { }
        flush()
      }
    }
    return wire
  }

  /**
   * Counts a binding that is not a composable's, as [bind]'s does (MS4-44: a guest composition's
   * `FocusManager`, which whichever widget is the composition's anchor carries): commands may be sent
   * while it holds. Returns its release, which takes effect once however often it is called. A field
   * read is recorded by [bind]'s effect only, so an object bound this way alone has no observed fields.
   */
  public fun attach(): () -> Unit {
    bound++
    var released = false
    return {
      if (!released) {
        released = true
        unbound()
      }
    }
  }

  private inner class Binding : RememberObserver {
    init {
      bound++
    }

    private var released = false

    private fun release() {
      if (!released) {
        released = true
        unbound()
      }
    }

    // The bindings the same recomposition ended are released by now, so a widget that replaces another is not a second one.
    override fun onRemembered() {
      if (bound > 1) secondWidget?.invoke()
    }

    override fun onForgotten() = release()
    override fun onAbandoned() = release()
  }

  /** Moves the fields read since the last flush into the observed set, which [wire] reads. */
  private fun flush() {
    if (publishedQuiet != quiet) publishedQuiet = quiet.toSet()
    if (queued.isEmpty()) return
    for (m in queued.toList()) {
      if (seen.add(m)) observed += m
    }
    queued.clear()
  }

  /** The property the guest sends. */
  public val wire: RemoteObjectWire
    get() = RemoteObjectWire(
      id,
      type,
      init(),
      observed.toList(),
      pending.filter(::onWire),
      restore,
      // A quiet field has a threshold nothing crosses.
      thresholds.toMap() + publishedQuiet.associateWith { listOf(Float.MAX_VALUE) },
    )

  /** The host used an answer given ahead ([AskedAhead]): called with the entry's name. Set by the state's factory. */
  public var onAsked: ((JsonElement) -> Unit)? = null

  /** The host's report, from the widget's event. */
  public fun onHostReport(report: RemoteReport) {
    for ((k, v) in report.fields) {
      if (k < 0) continue // `AskedAhead.field`, below
      setField(k, v)
      if (k in restore) settled[k] = v
    }
    // A settled value is the newest the host knows of the field: a read before any `fields` report sees it too.
    for ((k, v) in report.settled) {
      settled[k] = v
      setField(k, v)
    }
    for ((s, result) in report.done) {
      pending.removeAll { it.seq == s }
      waiting.remove(s)?.complete(result)
    }
    for ((s, message) in report.failed) {
      pending.removeAll { it.seq == s }
      waiting.remove(s)?.completeExceptionally(RemoteCommandException(message))
    }
    for (s in report.cancelled) {
      pending.removeAll { it.seq == s }
      waiting.remove(s)?.cancel(CancellationException("$name: the host cancelled the command"))
    }
    purgeDead()
    if (pending.isEmpty()) onDrained?.invoke()
    // Last: the app's code sees the values of the same report.
    for ((k, v) in report.fields) if (k < 0) onAsked?.invoke(v)
  }

  public companion object {
    private var counter = 0

    /**
     * The number of the last command any object of this guest sent. One sequence for all of them: two states can take turns on one
     * widget, whose event then brings the second what the host still had to say of the first one's command. Counted per object, the
     * two would have a command of the same number, and the late answer would complete the wrong one.
     */
    private var commands = 0

    /** A name no other object of this guest has. */
    public fun nextId(): String = "r${++counter}"
  }
}

/**
 * What a remote object's guest factory saves for process death. The host's state dies with the
 * process, but the guest's saved state (its `SaveableStateRegistry`, which the host keeps) does
 * not, so the factory saves the values of the state's restorable fields ([live]: the newest value the
 * host reported of each, `currentPage` for a pager) and, after a restore, passes them back as the host
 * factory's arguments (`initialPage`): the host creates its state already where it was. [saved] holds
 * what the last save kept; the factory takes it over (and clears it) as soon as it has seeded the object.
 *
 * The guest's saved state outlives the process in a host that uses `TreehouseContent`, which keeps it in the
 * activity's own (docs/DEVICE_HOST.md, "What a screen saves").
 */
@dev.keliver.compose.wire.KeliverGeneratedApi
public class RemoteRestore {
  public var saved: JsonObject? = null
  public var live: (() -> JsonObject)? = null

  public companion object {
    /** The factory's `rememberSaveable` saver: a JSON text of the restorable fields. */
    public val Saver: Saver<RemoteRestore, String> = Saver(
      save = { r -> JsonObject(r.saved.orEmpty() + r.live?.invoke().orEmpty()).toString() },
      restore = { text -> RemoteRestore().also { it.saved = Json.parseToJsonElement(text) as JsonObject } },
    )
  }
}
