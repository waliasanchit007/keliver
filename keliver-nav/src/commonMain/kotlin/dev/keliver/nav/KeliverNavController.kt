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
package dev.keliver.nav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import dev.keliver.nav.entry.KindController
import dev.keliver.nav.entry.KindEntry
import dev.keliver.nav.entry.RevealEngine
import kotlin.reflect.typeOf
import kotlinx.serialization.KSerializer

/**
 * Guest-side typed navigation controller. Owns a back stack of routes
 * of type [R] (typically a sealed interface with `@Serializable`
 * subclasses); exposes navigate / pop / popUntil / replaceAll. The
 * stack lives entirely in the guest — the host learns about route
 * changes only via integrations adopters opt into (deferred to a
 * future release).
 *
 * Each navigate call assigns the new entry a monotonically increasing
 * id; [KeliverNavHost] uses these ids as `SaveableStateHolder` keys so
 * each stack entry's `rememberSaveable` state survives a navigate-away-
 * and-back round-trip. When an entry is popped or replaced its state
 * slot is cleared.
 *
 * Construct via [rememberKeliverNavController] in a `@Composable`:
 *
 * ```
 * @Serializable sealed interface Route {
 *     @Serializable data object Home : Route
 *     @Serializable data class QuoteDetail(val id: String) : Route
 * }
 *
 * @Composable
 * fun App() {
 *     val nav = rememberKeliverNavController<Route>(start = Route.Home)
 *     KeliverNavHost(nav) { route ->
 *         when (route) {
 *             is Route.Home        -> HomeScreen()
 *             is Route.QuoteDetail -> QuoteDetailScreen(route.id)
 *         }
 *     }
 * }
 * ```
 */
@Stable
public class KeliverNavController<R : Any> internal constructor(private var nextId: Long, restored: List<NavEntry<R>>) {
  internal constructor(initialRoute: R) : this(1L, listOf(NavEntry(0L, initialRoute)))

  internal val nextIdToSave: Long get() = nextId

  internal fun nextEntryId(): Long = nextId++

  /** NF5 B2: the prepared kinds' entries. Idle (and free) until a host declares kinds. */
  internal val kindController = KindController(this)

  // Backing list — Compose-observable; reads recompose, writes trigger
  // recomposition of every reader of `current` / `backstack` / `canPop`.
  internal val entries = mutableStateListOf<NavEntry<R>>().apply { addAll(restored) }

  /** The route at the top of the stack — what [KeliverNavHost] is rendering. */
  public val current: R get() = entries.last().route

  /** Read-only view of the stack, bottom-to-top (root first, current last). */
  public val backstack: List<R> get() = entries.map { it.route }

  /**
   * `true` if there is more than one entry — i.e. a [pop] would change
   * which route is displayed. Useful for showing / hiding a back button.
   */
  public val canPop: Boolean get() = entries.size > 1

  /**
   * The entry composed ahead of its tap (NF3, [prepare]), not yet on the stack; null if none. Any
   * change to the stack other than pushing it drops it.
   */
  internal var prepared: NavEntry<R>? by mutableStateOf(null)
    private set

  /**
   * Push [route] onto the back stack. If [route] equals the route being prepared ([prepare]), the
   * prepared entry is pushed: a [KeliverNavHost] shows the composition it already has.
   */
  @OptIn(ExperimentalKeliverNavApi::class)
  public fun navigate(route: R) {
    val ahead = prepared
    prepared = null
    // A result is for the visit it was passed to: one the covered entry has not received is dropped.
    entries.last().results.clear()
    // NF5 B2: a kind whose entry is prepared is bound in place (its route and epoch, one snapshot); else as before.
    if (kindController.tryBind(route) != null) return
    entries.add(if (ahead != null && ahead.route == route) ahead else NavEntry(nextId++, route))
  }

  /**
   * Drops [kind]'s prepared or parked entry, if any: its compositions are disposed and the next open of the kind composes
   * fresh (NF5 B2). A kind that is bound (on the stack) is not touched.
   */
  @ExperimentalKeliverNavApi
  public fun discard(kind: KeliverNavKind<R, *>) {
    kindController.discard(kind)
  }

  /**
   * Drops every prepared or parked kind entry, for [reason] (B3's memory-pressure and background policy; reported to the
   * [listener] as [KeliverNavListener.preparedDropped] with that reason). A call that is running is never interrupted: this
   * runs between calls, so no call is lost half done. A kind bound on the stack is not touched.
   */
  @ExperimentalKeliverNavApi
  public fun discardAll(reason: KeliverNavDiscardReason) {
    kindController.discardAll(
      when (reason) {
        KeliverNavDiscardReason.MemoryPressure -> KeliverNavDropReason.MemoryPressure
        KeliverNavDiscardReason.Background -> KeliverNavDropReason.Background
      },
    )
  }

  /**
   * Decides, before every call of a kind's preparation, whether it may run in this frame (B3's idle policy hooks in here;
   * see [KeliverNavPreparationGate] for the contract and for how a closed gate wakes the driver). Snapshot state:
   * assigning a gate wakes the driver. Default: always open.
   */
  @ExperimentalKeliverNavApi
  public var preparationGate: KeliverNavPreparationGate
    get() = kindController.gate
    set(value) {
      // A KeliverNavIdle serves this controller only while its host runs it (the driver starts and stops it, keyed on the
      // gate): replacing the gate takes the old one away, so it can no longer discard this controller's kinds.
      kindController.gate = value
    }

  /** Reports prepared kinds' calls, drops, parks and disposals ([KeliverNavListener]). Default: nothing. */
  @ExperimentalKeliverNavApi
  public var listener: KeliverNavListener
    get() = kindController.listener
    set(value) {
      kindController.listener = value
    }

  /** How many preparation calls the prepared kinds have left to run, all kinds together; read in a snapshot, it changes as calls run. */
  @ExperimentalKeliverNavApi
  public val pendingCalls: Int get() = kindController.pendingCalls

  /**
   * A finger went down on something that opens [route] (NF3; usually called by [prepareOnPress],
   * from the host's press signal): a [KeliverNavHost] with a retention composes it now, hidden, and
   * a [navigate] to an equal route then shows that composition instead of composing it. One at a
   * time: a second call with another route replaces the first. Without a retention it is composed
   * at the [navigate], as before. Its effects run now: see [KeliverNavPreparedStack].
   */
  @ExperimentalKeliverNavApi
  public fun prepare(route: R) {
    if (prepared?.route == route) return
    prepared = NavEntry(nextId++, route)
  }

  /** The press on [route] ended without a click: drop its composition, if it is being prepared. */
  @ExperimentalKeliverNavApi
  public fun cancelPreparation(route: R) {
    if (prepared?.route == route) prepared = null
  }

  /**
   * Pops the top entry. Returns `true` if a pop happened, `false` if
   * already at the root (no-op). System-back integration typically does:
   *
   * ```
   * BackHandler(enabled = nav.canPop) { nav.pop() }
   * ```
   */
  public fun pop(): Boolean {
    prepared = null
    return popTop() != null
  }

  /** Pops the top entry (parking or disposing a kind's as [pop] does); null at the root. Does not touch [prepared]. */
  internal fun popTop(): NavEntry<R>? {
    if (entries.size <= 1) return null
    val popped = entries.removeAt(entries.lastIndex)
    kindController.afterRemove(popped, park = true)
    return popped
  }

  /**
   * Attaches the guest's reveal engine (NF5 B2 S6, docs/SHOW_BEFORE_COMPUTE.md 3.2) to [channel] and returns its event
   * entry points, which the container's `reveal`, `cancelReveal` and `revealLive` events call (B4). An earlier engine is
   * closed. The engine answers and cancels only where the host has kinds active ([KeliverNavKinds] on a host with
   * retained container 2); nothing is attached unless a host with the reveal feature calls this, so an app without it
   * behaves as before.
   */
  internal fun attachRevealChannel(channel: RevealChannel): KeliverNavReveal {
    kindController.reveal?.close()
    val engine = RevealEngine(this, channel)
    kindController.reveal = engine
    return engine
  }

  /**
   * Pops entries until [predicate] returns `true` for the new top, or
   * the root is reached. Returns whether [predicate] matched the entry
   * we stopped at — `false` means we popped to root and the root didn't
   * match.
   *
   * Example: pop everything back to a named search route:
   *
   * ```
   * nav.popUntil { it is Route.Search }
   * ```
   */
  public fun popUntil(predicate: (R) -> Boolean): Boolean {
    prepared = null
    while (entries.size > 1 && !predicate(entries.last().route)) {
      kindController.afterRemove(entries.removeAt(entries.lastIndex), park = true)
    }
    return predicate(entries.last().route)
  }

  /**
   * Replaces the entire stack with a single new root [route]. Every
   * previously-saved entry state slot is orphaned and cleaned up by
   * [KeliverNavHost]'s next composition.
   */
  public fun replaceAll(route: R) {
    prepared = null
    clearEntries()
    entries.add(NavEntry(nextId++, route))
  }

  /**
   * Replaces the entire stack with [routes], bottom first (a deep link: `[Home, List, Detail(7)]`).
   * As with [replaceAll], every previous entry is disposed, retained or not, and its saved state is
   * dropped. Only the new top is composed; the entries below it are composed when back reaches them
   * (a retained stack keeps only entries it has composed, so a deep link costs one screen).
   */
  public fun replaceStack(routes: List<R>) {
    require(routes.isNotEmpty()) { "routes must not be empty" }
    prepared = null
    clearEntries()
    for (route in routes) entries.add(NavEntry(nextId++, route))
  }

  /** The stack is replaced: every entry goes, a kind's disposed (not parked: a replaced stack drops its state). */
  private fun clearEntries() {
    val old = entries.toList()
    entries.clear()
    old.forEach { kindController.afterRemove(it, park = false) }
  }

  /**
   * Pops the top entry and hands [value] to the entry below, which receives it in
   * [LaunchedOnResult] for [key] (once). Returns `false`, and delivers nothing, at the root.
   * A result that entry has not received when it is covered again is dropped, and that includes a
   * [navigate] in the same frame (`popWithResult(...)` then `navigate(...)` in one click handler):
   * listeners read results only after the change is applied, by which time [navigate] has dropped
   * it, even on a retained screen whose listener is already running. Results are not saved: a
   * result not yet received when the guest is recreated is lost.
   */
  @ExperimentalKeliverNavApi
  public fun <T> popWithResult(key: KeliverNavResultKey<T>, value: T): Boolean {
    prepared = null
    if (entries.size <= 1) return false
    kindController.afterRemove(entries.removeAt(entries.lastIndex), park = true)
    entries.last().results[key] = NavResult(value)
    return true
  }

  /**
   * Pops entries above the entry with [id], if it is in the stack (a host went back to it on its
   * own); otherwise changes nothing.
   */
  internal fun popToEntry(id: Long) {
    prepared = null
    if (entries.none { it.id == id }) return
    while (entries.last().id != id) {
      kindController.afterRemove(entries.removeAt(entries.lastIndex), park = true)
    }
  }
}

/**
 * Internal record paired with each route to key the SaveableStateHolder. Compared by identity (NF5 B2: a kind's
 * entry keeps its id, and so this record, across park and unpark, and its route changes in place).
 */
internal class NavEntry<R : Any>(val id: Long, route: R) {
  private val routeState = mutableStateOf<Any?>(route)

  /** The route this entry shows. A prepared kind's entry has none until it is bound. */
  @Suppress("UNCHECKED_CAST")
  var route: R
    get() {
      val value = routeState.value
      check(value !== Unbound) { "entry $id has no route: it is prepared and not bound" }
      return value as R
    }
    set(value) {
      routeState.value = value
    }

  /** NF5 B2: the kind's entry that owns this one, while it is not disposed. */
  var kindEntry: KindEntry<R>? = null

  /** The kind's entry left the stack (a park): no route until the next bind. */
  fun unbind() {
    routeState.value = Unbound
  }

  override fun toString(): String = "NavEntry(id=$id)"

  /**
   * Results handed to this entry by [KeliverNavController.popWithResult], by key (compared by
   * identity), not yet received. Cleared when the entry is covered again.
   */
  @OptIn(ExperimentalKeliverNavApi::class)
  val results: SnapshotStateMap<KeliverNavResultKey<*>, NavResult> = mutableStateMapOf()

  companion object {
    private val Unbound = Any()

    /** The entry of a prepared kind: it has an id (its saved-state key) and no route yet. */
    @Suppress("UNCHECKED_CAST")
    fun <R : Any> unbound(id: Long): NavEntry<R> = NavEntry(id, Unbound as R)
  }
}

/** A result value, boxed so a null result is told apart from none. */
internal class NavResult(val value: Any?)

/**
 * Compose factory — remembers a [KeliverNavController] across
 * recompositions. The controller's identity stays stable for the
 * lifetime of the surrounding `@Composable`.
 *
 * Saved as Navigation's own `NavController` is (`rememberSaveable`): after a rotation or a process death on Android the
 * stack comes back, and with it what every screen on it saved. As there, the routes must be `@Serializable`: the sealed
 * type and every route. A stack whose routes are not starts again at [start], and the guest's log says so.
 *
 * Not saved: a result not yet received ([KeliverNavController.popWithResult]), and a screen that is only prepared.
 */
@Composable
public inline fun <reified R : Any> rememberKeliverNavController(start: R): KeliverNavController<R> =
  rememberSavedKeliverNavController(start, { routeSerializerOrNull(typeOf<R>()) })

/**
 * [rememberKeliverNavController] for code that does not know its route type at compile time (a generic one), or whose
 * routes need a serializer of their own. With [routeSerializer] null the stack is not saved.
 */
@Composable
public fun <R : Any> rememberKeliverNavController(start: R, routeSerializer: KSerializer<R>?): KeliverNavController<R> =
  rememberSavedKeliverNavController(start, { routeSerializer }, report = null)
