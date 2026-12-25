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
package dev.keliver.nav.entry

import androidx.compose.runtime.Applier
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateList
import dev.keliver.nav.ExperimentalKeliverNavApi
import dev.keliver.nav.KeliverNavController
import dev.keliver.nav.KeliverNavDropReason
import dev.keliver.nav.KeliverNavEntryLifecycle
import dev.keliver.nav.KeliverNavIdle
import dev.keliver.nav.KeliverNavKind
import dev.keliver.nav.KeliverNavKindFrame
import dev.keliver.nav.KeliverNavKinds
import dev.keliver.nav.KeliverNavListener
import dev.keliver.nav.KeliverNavPreparationGate
import dev.keliver.nav.NavEntry
import dev.keliver.nav.NoKeliverNavListener
import dev.keliver.nav.OpenKeliverNavGate
import kotlin.coroutines.CoroutineContext
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope

/** What the host's main composition hands the controller to compose a kind's entry (the applier, loop and effects, the frame). */
@OptIn(ExperimentalKeliverNavApi::class)
internal class KindEnv(
  val applier: Applier<*>,
  /** The context an entry composition's recomposer loop runs in (its frame clock). */
  val loopContext: () -> CoroutineContext,
  /** Where released effects run. */
  val effects: CoroutineDispatcher,
  val frame: KeliverNavKindFrame,
  val stateHolder: SaveableStateHolder,
)

/**
 * The controller's prepared kinds (docs/nf5-b2/DESIGN.md 2.1, 2.3): at most one [KindEntry] per kind
 * ([prepared], parked ones included; at most [MAX_PREPARED_KINDS] kinds), [prepare], [discard], the bind, the
 * park and its check, and the **driver's** plan: one call per frame (the plan of a simple kind is C0, the
 * entry starts, and C1, its content composes), each started only when the internal gate allows (always,
 * in S1: the public gate is B3's).
 */
@OptIn(ExperimentalKeliverNavApi::class)
internal class KindController<R : Any>(private val controller: KeliverNavController<R>) {
  /** The host's kinds while this controller's host has them active (retained container 2, a kind frame); else null. */
  var kinds: KeliverNavKinds<R>? = null

  var env: KindEnv? = null

  /** The reveal engine, while a container attached a channel (NF5 B2 S6); null: no reveals, everything as before. */
  var reveal: RevealEngine<R>? by mutableStateOf(null)

  /** Prepared or parked entries, at most one per kind, in the order they were made. */
  val prepared: SnapshotStateList<KindEntry<R>> = mutableStateListOf()

  /**
   * B1's finding ("Coalesced park"): a parked entry is bound only once its park has been COMPOSED. A park
   * and a bind that coalesce into one composition would recompose `Detail(1)` straight into `Detail(3)`,
   * and state remembered without the route as a key would show item 1's data under item 3. With the rule
   * such a tap composes the park first, in its own task ([composeParkNow]). False only to show the hazard in a test.
   */
  var bindOnlyComposedParks: Boolean = true

  /** Debug and test: entries parked, and disposed at a park because a coroutine from the visit lived on. */
  var parks: Int = 0
    private set
  var leakedParks: Int = 0
    private set

  /** The gate asked before every call (3.4); snapshot state, so assigning another wakes the driver. Default: open. */
  var gate: KeliverNavPreparationGate by mutableStateOf(OpenKeliverNavGate)

  /** What the app set. The controller reports through [safe], never through this directly. */
  var listener: KeliverNavListener = NoKeliverNavListener
    set(value) {
      field = value
      listenerFailureReported = false
    }
  private var listenerFailureReported = false

  /**
   * Debug: what the controller found wrong in the app's own code (a listener that threw, a gate that can never wake
   * the driver). keliver-nav has no other place that reports errors in debug, so this is the smallest one: the first of
   * each is also written with `println` (the way the repo's listeners report, sample/TESTING.md), once.
   */
  val debugErrors: MutableList<String> = mutableListOf()

  internal fun reportDebug(message: String) {
    debugErrors += message
    println("keliver-nav: $message")
  }

  /**
   * Why this controller's host has no kinds active although the app declared some, with the fix; null while they are active,
   * and null where inline is right (the editor, a host older than features: it declares none). Set by the host's composition.
   */
  var inactiveReason: String? = null

  /** True: the reason is reported only when the app composes a `KeliverNavPrepare` (no frame was provided at all, the way an app with preparation off is). */
  var inactiveOnlyWhenPreparing: Boolean = false
  private var inactiveReported = false

  /** Says [inactiveReason] once per controller (debug); [fromPrepare]: called by a `KeliverNavPrepare`. */
  fun reportInactiveOnce(fromPrepare: Boolean) {
    val reason = inactiveReason ?: return
    if (inactiveReported || (inactiveOnlyWhenPreparing && !fromPrepare)) return
    inactiveReported = true
    reportDebug(reason)
  }

  /** The listener, guarded: one that throws must not break a tap, a back or the host. Reported once per listener set. */
  private val safe: KeliverNavListener = object : KeliverNavListener {
    private inline fun guard(block: () -> Unit) {
      try {
        block()
      } catch (e: Throwable) {
        if (e is kotlinx.coroutines.CancellationException) throw e
        if (!listenerFailureReported) {
          listenerFailureReported = true
          reportDebug("the KeliverNavListener threw ${e::class.simpleName}: ${e.message}; further failures of this listener are ignored silently")
        }
      }
    }

    override fun prepareCall(kind: KeliverNavKind<*, *>, callIndex: Int, millis: Long) =
      guard { listener.prepareCall(kind, callIndex, millis) }

    override fun preparedDropped(kind: KeliverNavKind<*, *>, reason: KeliverNavDropReason, callIndex: Int) =
      guard { listener.preparedDropped(kind, reason, callIndex) }

    override fun prepareTooSlow(kind: KeliverNavKind<*, *>, callIndex: Int, millis: Long, marked: Boolean) =
      guard { listener.prepareTooSlow(kind, callIndex, millis, marked) }

    override fun parked(kind: KeliverNavKind<*, *>) = guard { listener.parked(kind) }

    override fun disposed(kind: KeliverNavKind<*, *>, leaked: Boolean) = guard { listener.disposed(kind, leaked) }

    override fun preparedAgain(kind: KeliverNavKind<*, *>, count: Int) = guard { listener.preparedAgain(kind, count) }

    override fun reprepareStopped(kind: KeliverNavKind<*, *>, count: Int) = guard { listener.reprepareStopped(kind, count) }
  }

  // --- B3: what the screens want prepared, and preparing it again (the idle policy's part of the controller) ---

  /**
   * A [KeliverNavPrepare] that is composed: [kind], for the screen of [owner] (null outside a host's entry) whose
   * lifecycle is [lifecycle] (always visible outside a retained stack). [discarded]: the app called `discard` for the kind
   * after this was composed, so the kind is not prepared again for it (entering the screen again composes a new one).
   */
  class Wanted<R : Any>(
    val kind: KeliverNavKind<R, *>,
    val owner: NavEntry<*>?,
    val lifecycle: State<KeliverNavEntryLifecycle>,
  ) {
    var discarded: Boolean = false
  }

  /** The composed `KeliverNavPrepare`s, in the order they were composed: the order kinds are prepared again in. */
  val wanted: SnapshotStateList<Wanted<R>> = mutableStateListOf()

  /** How many times in a row each kind was prepared again (reset by a park that passes its check). Reported, not the bound. */
  private val repreparations = HashMap<KeliverNavKind<R, *>, Int>()
  private val stoppedReported = HashSet<KeliverNavKind<R, *>>()

  /** Parks of the kind that leaked, in a row (the idle policy's bound; a park that passes its check resets it). */
  private val leakDrops = HashMap<KeliverNavKind<R, *>, Int>()

  /** Taps that dropped the kind's entry, in a row (a cap of its own; a successful bind resets it). */
  private val tapDrops = HashMap<KeliverNavKind<R, *>, Int>()

  /** True while the driver's own writes (a call, a re-preparation) are being applied: they are not "something happened". */
  var ownWrites: Boolean = false
    private set

  fun repreparationsOf(kind: KeliverNavKind<R, *>): Int = repreparations[kind] ?: 0

  fun want(kind: KeliverNavKind<R, *>, owner: NavEntry<*>?, lifecycle: State<KeliverNavEntryLifecycle>): Wanted<R> {
    val w = Wanted(kind, owner, lifecycle)
    wanted.add(w)
    prepare(kind)
    return w
  }

  fun unwant(w: Wanted<R>) {
    wanted.remove(w)
  }

  /** True once the idle policy gave up on [kind]: too many leaked parks in a row, or too many taps that dropped it. */
  private fun boundUsed(kind: KeliverNavKind<R, *>, idle: KeliverNavIdle): Boolean =
    (leakDrops[kind] ?: 0) > idle.maxReprepares || (tapDrops[kind] ?: 0) >= idle.maxTapReprepares

  private fun onStack(kind: KeliverNavKind<R, *>): Boolean {
    val kinds = kinds ?: return false
    return controller.entries.any { kinds.kindOf(it.route) === kind }
  }

  /**
   * The kind to prepare again now, or null: only under [KeliverNavIdle], for the first wanted kind (in composed order)
   * that has no entry, is not too slow, has not used up its bound, whose screen asked for it ([Wanted.owner]'s lifecycle
   * is `Visible`; always, with no owner), that the app did not `discard`, and no entry of which is on the controller's
   * stack; and only when the idle gate is open. Read in a snapshot, so the driver wakes when the answer changes.
   */
  fun reprepareCandidate(): KeliverNavKind<R, *>? {
    val idle = gate as? KeliverNavIdle ?: return null
    if (env == null || !active || prepared.size >= MAX_PREPARED_KINDS) return null
    for (w in wanted) {
      val kind = w.kind
      if (kind in tooSlow || prepared.any { it.kind === kind }) continue
      if (w.discarded || w.lifecycle.value != KeliverNavEntryLifecycle.Visible || onStack(kind)) continue
      if (boundUsed(kind, idle)) continue
      // The first kind that waits holds the ones behind it, as the driver's calls do.
      return if (idle.maySpendCall(kind, 0)) kind else null
    }
    return null
  }

  fun reprepare(kind: KeliverNavKind<R, *>) {
    if (prepared.any { it.kind === kind }) return
    val n = repreparationsOf(kind) + 1
    repreparations[kind] = n
    ownWrites = true
    prepare(kind)
    safe.preparedAgain(kind, n)
  }

  /** After the driver's own writes: delivers their apply notifications while they still count as its own. */
  fun settleOwnWrites() {
    if (!ownWrites) return
    Snapshot.sendApplyNotifications()
    ownWrites = false
  }

  /** The time source calls are measured with; tests inject their own and never assert wall time. */
  var timeSource: TimeSource = TimeSource.Monotonic

  /**
   * A call's limit in ms of guest work (provisional: 100 on the A12). A preparation with a call over twice it is a strike
   * against its kind ([SLOW_PREPARATIONS_TO_MARK] of them in a row mark it, [tooSlow]). What the time covers: the frame
   * callback that runs the call (the plan's step), NOT the emit that applies its nodes later.
   */
  var callLimitMillis: Long = CALL_LIMIT_MILLIS

  /**
   * Kinds marked too slow: [SLOW_PREPARATIONS_TO_MARK] preparations in a row each had a call over twice the limit. Not
   * prepared again (Q6) until the app next returns to the front ([forgetSlowPreparations]). The slow call that completes
   * the mark keeps a finished entry for the next tap; an unfinished one is dropped. Snapshot state: the idle policy's
   * search for a kind to prepare reads it, and wakes when a mark goes.
   */
  val tooSlow: SnapshotStateList<KeliverNavKind<R, *>> = mutableStateListOf()

  /** Preparations in a row, per kind, that had a call over twice the limit; a preparation without one starts it over. */
  private val slowPreparations = HashMap<KeliverNavKind<R, *>, Int>()

  /**
   * The app returned to the front: every mark and strike goes. The limit is wall-clock time, so a busy stretch (a slow
   * or hot phone, a cold start) must not cost a kind its preparation for as long as the app lives.
   */
  fun forgetSlowPreparations() {
    slowPreparations.clear()
    tooSlow.clear()
  }

  /** True while a call runs: the gate must never be asked then (a test's check). */
  var callRunning: Boolean = false
    private set

  val active: Boolean get() = kinds != null

  /** Calls left in all prepared entries' plans: read in a snapshot, so a reader hears when it changes. */
  val pendingCalls: Int get() = prepared.sumOf { it.pendingCalls }

  fun preparedIds(): List<Long> = prepared.map { it.nav.id }

  fun prepare(kind: KeliverNavKind<R, *>) {
    if (!active) return
    if (prepared.any { it.kind === kind }) return
    if (prepared.size >= MAX_PREPARED_KINDS) return
    if (kind in tooSlow) return
    val nav = NavEntry.unbound<R>(controller.nextEntryId())
    val entry = KindEntry(kind, nav)
    nav.kindEntry = entry
    prepared.add(entry)
  }

  /**
   * Drops [kind]'s prepared or parked entry: its compositions are disposed. The app's own call: the idle policy does not
   * undo it for the screens composed now (it prepares again only for a screen entered after this).
   */
  fun discard(kind: KeliverNavKind<R, *>) {
    wanted.forEach { if (it.kind === kind) it.discarded = true }
    val entry = prepared.firstOrNull { it.kind === kind } ?: return
    dispose(entry, KeliverNavDropReason.Discarded)
  }

  fun discardAll(reason: KeliverNavDropReason) {
    prepared.toList().forEach { dispose(it, reason) }
  }

  /**
   * Disposes [entry]'s compositions. A [reason] reports the drop of a prepared or parked entry to the listener
   * ([KeliverNavListener.preparedDropped]); `disposed` is reported for every entry, a bound one included.
   */
  fun dispose(entry: KindEntry<R>, reason: KeliverNavDropReason = KeliverNavDropReason.NotKept, leaked: Boolean = false) {
    if (entry.phase == KindPhase.Disposed) return
    val dropped = entry.phase != KindPhase.Bound
    val callIndex = entry.callIndex
    entry.phase = KindPhase.Disposed
    entry.disposeAll()
    prepared.remove(entry)
    // An entry still on the stack (evicted from the retention window) is an ordinary entry from now on.
    entry.nav.kindEntry = null
    if (dropped) safe.preparedDropped(entry.kind, reason, callIndex)
    safe.disposed(entry.kind, leaked)
    val idle = gate as? KeliverNavIdle
    val kind = entry.kind
    // Only a leaked park and a tap count against the kind: a drop for memory, the background, `discard` or the host leaving is
    // not its fault.
    if (reason == KeliverNavDropReason.LeakedPark) leakDrops[kind] = (leakDrops[kind] ?: 0) + 1
    if (dropped && reason == KeliverNavDropReason.Tap) tapDrops[kind] = (tapDrops[kind] ?: 0) + 1
    if (idle != null && dropped && boundUsed(kind, idle) && wanted.any { it.kind === kind } && stoppedReported.add(kind)) {
      safe.reprepareStopped(kind, repreparationsOf(kind))
    }
  }

  // --- The driver's plan: C0 (the entry starts), C1 (its content composes). One call per frame. ---

  private fun nextCall(): KindEntry<R>? =
    prepared.firstOrNull { it.phase == KindPhase.Planned || (it.phase == KindPhase.Started && it.node != null) }

  /** Whether a call is waiting: read in a snapshot, so the driver wakes when it appears. */
  fun hasWork(): Boolean = env != null && nextCall() != null

  /**
   * What the gate says about the next call, asked inside a snapshot read so that what the gate reads wakes the driver
   * (the driver's wait while a gate is closed); false when no call is waiting.
   */
  fun gateOpen(): Boolean {
    val entry = nextCall() ?: return false
    if (env == null) return false
    val gate = gate
    val kind = entry.kind
    val index = entry.callIndex
    var reads = 0
    // Only what the gate itself reads counts, so the arguments are read before.
    val open = Snapshot.observe(readObserver = { reads++ }) { gate.maySpendCall(kind, index) }
    // A closed gate that read no snapshot state can never wake the driver (a clock, a plain var: B3's quiet period is
    // that trap): say so, once per gate.
    // KeliverNavIdle reads its own state first, so it tells separately that its `ready` answered false blind.
    val blind = reads == 0 || (gate as? KeliverNavIdle)?.readyAnsweredBlind == true
    if (!open && blind && gateReportedQuiet !== gate) {
      gateReportedQuiet = gate
      reportDebug(
        "the preparation gate answered false without reading any snapshot state, so nothing will ever wake the " +
          "driver for kind '${entry.kind.id}': keep what the gate waits for in a mutableStateOf and write it (KeliverNavPreparationGate; " +
          "for KeliverNavIdle, its `ready` must read snapshot state)",
      )
    }
    return open
  }

  private var gateReportedQuiet: KeliverNavPreparationGate? = null

  /**
   * Runs the next call, if the gate allows (it is asked here, before EVERY call, and never while one runs):
   * ONE call. Returns whether a call ran. A call over twice the limit is a strike against its kind and drops the entry
   * unless it is complete; the second strike in a row marks the kind [tooSlow].
   */
  fun runNextCall(): Boolean {
    val entry = nextCall() ?: return false
    val index = entry.callIndex
    if (!gate.maySpendCall(entry.kind, index)) return false
    val started = timeSource.markNow()
    ownWrites = true
    callRunning = true
    try {
      when (entry.phase) {
        KindPhase.Planned -> entry.phase = KindPhase.Started
        KindPhase.Started -> composeContent(entry)
        else -> Unit
      }
    } finally {
      callRunning = false
    }
    val millis = started.elapsedNow().inWholeMilliseconds
    safe.prepareCall(entry.kind, index, millis)
    if (millis > 2 * callLimitMillis) {
      // Q6 (two strikes, 2026-12-23): a preparation with a call over twice the limit is one strike (however many of its calls
      // were slow); the kind is marked at the second strike in a row (until the next return to the front). A slow call is always reported; the
      // entry that has an unfinished plan is dropped (the kind is prepared again under the usual policy unless marked), a
      // complete one is kept for the next tap (a tap pays nothing for it).
      var marked = false
      // `slowCall` is read only here and in the reset below: it is what makes a preparation ONE strike however many of its calls
      // were slow. With the two-call plan a slow call either drops the entry or finishes it, so it is false at every slow call
      // today; it is there for plans with sections (more calls per entry), where a second slow call of one entry must not count twice.
      if (!entry.slowCall) {
        entry.slowCall = true
        val strikes = (slowPreparations[entry.kind] ?: 0) + 1
        slowPreparations[entry.kind] = strikes
        if (strikes >= SLOW_PREPARATIONS_TO_MARK) {
          tooSlow += entry.kind
          marked = true
        }
      }
      safe.prepareTooSlow(entry.kind, index, millis, marked)
      if (!entry.complete) {
        dispose(entry, KeliverNavDropReason.TooSlow)
        // The second try waits for the NEXT quiet period: a slow call is almost always a busy moment (a cold start, a collection),
        // and a retry one frame later lands inside it. The drop closes the idle gate, as a guest change does. Without the idle gate
        // nothing is prepared again at all (`reprepareCandidate`), so there is nothing to hold back.
        (gate as? KeliverNavIdle)?.slowCallDropped()
      }
    } else if (entry.complete && !entry.slowCall) {
      // A preparation that finished with no slow call: the count starts over.
      slowPreparations.remove(entry.kind)
    }
    return true
  }

  private fun composeContent(entry: KindEntry<R>) {
    val env = env ?: return
    val composition = EntryComposition(
      CompositionRole.Content,
      env.applier,
      entry.node!!,
      CoroutineScope(env.loopContext()),
      env.effects,
    )
    entry.compositions += composition
    val controller = this
    composition.setContent { KindContent(controller, entry, env, composition) }
    entry.preparedBase = entry.changeCount()
    entry.phase = KindPhase.Prepared
  }

  // --- Bind, park ---

  /** How many parks were held back from their content so far: the driver's composition reads it, and tells that many a frame later. */
  var heldParks: Int by mutableIntStateOf(0)
    private set

  /** Whether a parked entry's content has not been told of its park. */
  fun hasUntold(): Boolean = prepared.any { it.untold }

  /**
   * Tells the parked contents of their parks, up to the [upTo]th held one: the driver, one frame after the frame that composed
   * those pops. A later park, whose pop is not composed yet, waits for its own turn.
   *
   * The park record is taken again here. Between the pop and this frame the content may have recomposed for other state, still
   * with the visit's route, and an effect it created then holds that route: it is the visit's, held or not, and if the park's
   * composition does not cancel it, it would start under the next visit's route. So it counts like one that existed at the hold.
   */
  fun tellParks(upTo: Int) {
    val due = prepared.filter { entry -> entry.untoldPark.let { it != null && it <= upTo } }
    if (due.isEmpty()) return
    ownWrites = true
    tell(due)
    settleOwnWrites()
  }

  private fun tell(due: List<KindEntry<R>>) {
    // Every composition of a held park had applied its bind (afterRemove), so the record is of all of them.
    due.forEach { it.parkRecord = ParkRecord(it.compositions.map { composition -> composition.effectsRoot }) }
    Snapshot.withMutableSnapshot { due.forEach { it.tell() } }
  }

  /**
   * A tap wants [entry] and its content has not composed the park yet (a tap within two frames of the back): the content is told
   * and composes the park HERE, in the tap's task, and [parkComposed] runs the check, exactly as they would have a frame or two
   * later. So the bind that follows starts from the shell. The check may dispose the entry (a coroutine of the visit outlived it).
   */
  private fun composeParkNow(entry: KindEntry<R>) {
    if (entry.untold) tell(listOf(entry))
    entry.compositions.toList().forEach { it.recomposeNow() }
  }

  /**
   * [route] to a kind whose entry is Prepared and complete, or parked: BINDS it in place
   * (same id and compositions; route and epoch written in ONE snapshot; its stack entry pushed), and arms the
   * release of its held effects for after each composition's bind recomposition applies (R-release). The
   * click's task does no composition work of its own, but for a park that has not been composed ([composeParkNow]). An entry
   * still being prepared, or whose park leaked or could not be composed, is dropped and null is returned: the route is composed
   * fresh, inline. (A content that THREW has also told the guest's handler, which a host treats as the end of the session.)
   * Null too for a route of no prepared kind.
   */
  fun tryBind(route: R): NavEntry<R>? {
    val kind = kinds?.kindOf(route) ?: return null
    reveal?.noteKindBind(kind.id)
    // The entry a reveal NAMES, if one is outstanding and it is of this kind (the host showed that one as the shell); else the
    // kind's first. The host picks by its own container order, this list may order differently.
    val named = reveal?.outstandingEntryKey()
    val entry = (named?.let { key -> prepared.firstOrNull { it.kind === kind && it.nav.id.toString() == key } })
      ?: prepared.firstOrNull { it.kind === kind }
      ?: return null
    if (entry.phase == KindPhase.Parked && entry.parkPending && bindOnlyComposedParks) {
      composeParkNow(entry)
      if (entry.phase == KindPhase.Disposed) return null // the check dropped it, and said why
    }
    val ready = entry.phase == KindPhase.Prepared ||
      (entry.phase == KindPhase.Parked && (!entry.parkPending || !bindOnlyComposedParks))
    if (!ready) {
      dispose(entry, KeliverNavDropReason.Tap)
      return null
    }
    entry.parkPending = false
    entry.parkRecord = null
    entry.parkReported.clear()
    tapDrops.remove(kind)
    stoppedReported.remove(kind)
    // A revealed bind counts its first show at revealLive (3.2); any other bind, now.
    val revealed = reveal?.isRevealing(entry.nav.id) == true
    Snapshot.withMutableSnapshot {
      prepared.remove(entry)
      entry.tell() // a bind is read by the content at once
      entry.route = kind.match(route)
      entry.epoch++
      entry.visitShows = if (revealed) 0 else 1
      entry.awaitingLive = revealed
      entry.nav.route = route
      entry.phase = KindPhase.Bound
      controller.entries.add(entry.nav)
    }
    if (revealed) reveal?.noteBound(entry.nav.id, entry.epoch)
    entry.releaseAfterApply()
    return entry.nav
  }

  /**
   * A kind's stack entry [nav] left the stack. A popped entry is PARKED (route null, epoch + 1, every dispatcher
   * held in this task, the coroutines of the visit recorded) unless the kind already has a prepared or parked
   * entry; the park check runs once every composition composed the park ([parkComposed]). An entry removed
   * otherwise ([park] false: the stack was replaced) is disposed.
   */
  fun afterRemove(nav: NavEntry<R>, park: Boolean) {
    @Suppress("UNCHECKED_CAST")
    val entry = nav.kindEntry as KindEntry<R>? ?: return
    if (entry.phase == KindPhase.Disposed) return
    // At most one entry per kind, and at most MAX_PREPARED_KINDS kinds at once, a park included: another kind's
    // entries are not displaced, this one is disposed (it could not have been kept by prepare either).
    if (!park || !active || prepared.any { it.kind === entry.kind } || prepared.size >= MAX_PREPARED_KINDS || !entry.complete) {
      dispose(entry, KeliverNavDropReason.NotKept)
      return
    }
    // A composition whose dispatcher is still ARMED at the hold has not applied its bind recomposition: the visit
    // ran nothing in it (what is queued never started and is not a leak), so its part of the record is empty.
    val visited = entry.compositions.filter { !it.held.armed }
    Snapshot.withMutableSnapshot {
      // The content is told of the park in the next frame (KindEntry.untold), so the back's frame composes the list only. Not
      // where the content has not composed the bind: keeping the bound values would compose a screen nobody saw.
      if (visited.size == entry.compositions.size) entry.holdContent(++heldParks)
      entry.route = null
      entry.epoch++
      entry.visitShows = 0 // the shell is shown by nobody
      entry.awaitingLive = false
      nav.unbind()
      entry.phase = KindPhase.Parked
      prepared.add(entry)
    }
    entry.holdAll()
    entry.parkRecord = ParkRecord(visited.map { it.effectsRoot })
    entry.parkReported.clear()
    entry.parkPending = true
    entry.preparedBase = entry.changeCount()
    parks++
    safe.parked(entry.kind)
  }

  /**
   * The park check, from each composition's first composition of the parked content (a `SideEffect` in it):
   * it runs once every composition has composed the park, over the coroutines recorded ([ParkRecord]).
   */
  fun parkComposed(entry: KindEntry<R>, who: Any) {
    if (!entry.parkPending) return
    entry.parkReported += who
    if (entry.parkReported.size < entry.compositions.size) return
    entry.parkPending = false
    entry.parkReported.clear()
    val record = entry.parkRecord
    val leaked = record?.leaked() ?: 0
    entry.parkRecord = null
    // The coroutine of the visit that is running this check: it is the one that called `navigate` (a `pop()`, then a
    // `navigate`), so it is alive only because it has not returned yet.
    val running = if (leaked > 0) entry.compositions.mapNotNull { it.held.running } else emptyList()
    if (running.isNotEmpty() && record!!.leaked(besides = running) == 0) {
      // Whether it ends cannot be known yet, so the entry is not bound (the route opens inline); not counted as a leak.
      dispose(entry, KeliverNavDropReason.Tap)
    } else if (leaked > 0) {
      leakedParks++
      dispose(entry, KeliverNavDropReason.LeakedPark, leaked = true)
    } else {
      // A park that passed its check: the kind is healthy, its bound starts over.
      repreparations.remove(entry.kind)
      leakDrops.remove(entry.kind)
      stoppedReported.remove(entry.kind)
    }
    entry.preparedBase = entry.changeCount()
  }

  /** The recompose-when-read hazard's debug counter: recompositions of prepared entries since they became prepared or parked. */
  fun preparedRecompositions(): Long = prepared.sumOf { it.changeCount() - it.preparedBase }

  companion object {
    /** At most this many kinds are prepared at once (docs/nf5-b2/DESIGN.md 2.3). */
    const val MAX_PREPARED_KINDS: Int = 2

    /** A call's limit: 100 ms of guest work on the A12, provisional (docs/nf5-b2/DESIGN.md 3.1). */
    const val CALL_LIMIT_MILLIS: Long = 100L

    /** Preparations in a row with a call over twice the limit that mark a kind too slow (Q6; one slow moment is not enough). */
    const val SLOW_PREPARATIONS_TO_MARK: Int = 2

    /** The calls of a simple kind's plan: C0 (the entry starts) and C1 (its content). */
    const val PLAN_CALLS: Int = 2
  }
}
