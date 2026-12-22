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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** How the data of a kind's screen arrives (docs/nf5-b2/DESIGN.md 3.3). Declared, and checked by the kind's tests (S5). */
@ExperimentalKeliverNavKindApi
public enum class KeliverNavDataArrives {
  /** In the route: everything the screen shows is in its route, so the bind carries the data. */
  Arguments,

  /** From a cache the app keeps, read at the bind. */
  Cache,

  /** From a fetch the screen starts: it arrives after the bind. */
  Fetch,
}

/**
 * A destination that can be prepared: composed, hidden, before its tap, and bound to a route in place at
 * the tap (NF5 B2, docs/nf5-b2/DESIGN.md). [R] is the app's route type and [A] the route type of this kind,
 * its bound route; the kind's content is composed once with `null` (the shell, the unbound screen) and is
 * handed the route at the bind.
 *
 * The constructor is private: a kind is made by a factory on the companion ([simple]), so later kinds and
 * overloads are additions. The kind's declaration is **outside composition** (a top-level `val`).
 *
 * ```
 * val ProfileKind = KeliverNavKind.simple<Route, Route.Profile>(id = "profile", match = { it as? Route.Profile }) { route ->
 *   ProfileScreen(route?.userId)            // null while it is the shell
 * }
 *
 * KeliverNavHost(controller, kinds = KeliverNavKinds(ProfileKind)) { route ->
 *   when (route) {
 *     Route.Home -> HomeScreen()
 *     is Route.Profile -> ProfileKind.Destination(route)   // composed here only when nothing was prepared
 *   }
 * }
 * KeliverNavPrepare(controller, ProfileKind)                 // on the list, once its data is there
 * ```
 *
 * The rules of a content that is composed before it has a route (SHOW_BEFORE_COMPUTE I6):
 * - **Coroutines wait for the bind.** `LaunchedEffect`, `produceState`, `collectAsState`, a `snapshotFlow` and
 *   anything launched into a remembered scope are held and start once the bind has applied.
 * - **Plain effect bodies do NOT wait.** A `DisposableEffect` or `SideEffect` body, and a [KeliverNavPrepare]
 *   inside the content, run when the content is composed, at PREPARE time, hidden, before any tap. What
 *   must not be in them: analytics, a read that marks something as seen or read, a request that changes
 *   the server's state, anything a user who never opens the screen must not have caused. Put it in a
 *   `LaunchedEffect` keyed on the route.
 * - Keep the previous visit's data out of the next with `val order = remember(id) { mutableStateOf<Order?>(null) }`
 *   and `LaunchedEffect(id) { if (id != null) order.value = load(id) }`. Not `produceState(null, id)`: a changed
 *   key restarts its producer but keeps its value, while `remember(id)` starts fresh in the same composition.
 *   Work that needs the item is written `route?.let { LaunchedEffect(it) { … } }`.
 *   An effect keyed on a constant outlives the visit and makes the entry unparkable (the park check disposes it).
 */
@ExperimentalKeliverNavKindApi
public class KeliverNavKind<R : Any, A : R> internal constructor(
  /** Unique among the kinds of one host. */
  public val id: String,
  internal val match: (R) -> A?,
  /** The title the host announces for the screen at the bind (accessibility, 3.2); null: none. */
  public val paneTitle: (() -> String)?,
  public val dataArrives: KeliverNavDataArrives,
  /** Routes the kind's generated tests open it with (S5). */
  public val samples: List<A>,
  /** Whether a press reveals it before the guest answers (B4). */
  public val revealable: Boolean,
  internal val plan: KindPlan<A>,
) {
  /**
   * The kind's screen for [route], composed **inline** in the caller: the path for a tap with nothing
   * prepared (or a host without retained container 2), and what a tap during a preparation composes. Call
   * it from the content lambda of [KeliverNavHost] for the kind's routes.
   */
  @Composable
  public fun Destination(route: A) {
    check(LocalKeliverNavController.current != null) {
      "Destination(route) outside a KeliverNavHost's content: call it from the content lambda of KeliverNavHost."
    }
    when (val p = plan) {
      is KindPlan.Simple -> p.content(route)
    }
  }

  private var revealMark by mutableStateOf(false)

  /** Whether a row marked `revealsPrepared` was ever made for this kind (snapshot state; the reveal's wire starts with the first). */
  internal val revealMarked: Boolean get() = revealMark

  /**
   * Called by `Modifier.revealsPrepared(kind)` (keliver-nav-core-frame) when it marks a row of this kind: from now on the host's
   * container is sent the reveal's wire. Until the first mark an app with kinds sends exactly what it sent without the reveal.
   * Not for apps: `revealsPrepared` calls it.
   */
  public fun noteRevealMark() {
    if (!revealMark) revealMark = true
  }

  override fun toString(): String = "KeliverNavKind($id)"

  public companion object {
    /**
     * A **simple** kind: one composition, composed in one go (at most 100 ms of guest work on the A12,
     * provisional), whose [content] takes the bound route, `null` while it is the shell.
     *
     * @param id unique among the kinds of one host.
     * @param match which routes are this kind (a typed extractor); null: not this kind.
     */
    public fun <R : Any, A : R> simple(
      id: String,
      match: (R) -> A?,
      paneTitle: (() -> String)? = null,
      dataArrives: KeliverNavDataArrives = KeliverNavDataArrives.Arguments,
      samples: List<A> = emptyList(),
      revealable: Boolean = true,
      content: @Composable (A?) -> Unit,
    ): KeliverNavKind<R, A> =
      KeliverNavKind(id, match, paneTitle, dataArrives, samples, revealable, KindPlan.Simple(content))

    /**
     * A **simple** kind whose routes are the ones of type [A]: `match` is `{ it as? A }`, so the declaration names the route type
     * once. The explicit `match` overload stays for a kind that matches on more than the class (a tab, a flag in the route).
     *
     * ```
     * val OrderKind = KeliverNavKind.simple<Route, Route.Order>(id = "order") { route -> OrderScreen(route?.id) }
     * ```
     *
     * [A] may be a sealed parent or an object route. A GENERIC route type (`Route.Page<T>`) is an erased, unchecked cast: `as? A`
     * cannot tell `Page<String>` from `Page<Int>`, so give such a kind the explicit `match`.
     *
     * @param id unique among the kinds of one host.
     * (`paneTitle` comes after `revealable`, so that a call with a positional `match` lambda as its second argument stays the other overload's.)
     */
    @ExperimentalKeliverNavKindApi
    public inline fun <R : Any, reified A : R> simple(
      id: String,
      dataArrives: KeliverNavDataArrives = KeliverNavDataArrives.Arguments,
      samples: List<A> = emptyList(),
      revealable: Boolean = true,
      noinline paneTitle: (() -> String)? = null,
      noinline content: @Composable (A?) -> Unit,
    ): KeliverNavKind<R, A> = simple(id, { route: R -> route as? A }, paneTitle, dataArrives, samples, revealable, content)
  }
}

/** What a kind is made of. S1 has the simple plan; S2 adds one for sectioned kinds, with no change to [KeliverNavKind]'s public face. */
@OptIn(ExperimentalKeliverNavKindApi::class)
internal sealed interface KindPlan<A> {
  class Simple<A>(val content: @Composable (A?) -> Unit) : KindPlan<A>
}

/** The kinds of one [KeliverNavHost]; each owns its `match`. Their ids must be unique. */
@ExperimentalKeliverNavKindApi
public class KeliverNavKinds<R : Any>(vararg kinds: KeliverNavKind<R, *>) {
  internal val kinds: List<KeliverNavKind<R, *>> = kinds.toList()

  init {
    val ids = this.kinds.map { it.id }
    require(ids.toSet().size == ids.size) { "kind ids must be unique: $ids" }
  }

  internal fun kindOf(route: R): KeliverNavKind<R, *>? = kinds.firstOrNull { it.match(route) != null }
}
