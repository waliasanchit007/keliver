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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.InternalComposeApi
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.currentComposer
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.structuralEqualityPolicy
import dev.keliver.compose.BackHandler
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.nav.entry.KindContentHost
import dev.keliver.nav.entry.KindDriver
import dev.keliver.nav.entry.KindEntryEmit
import dev.keliver.nav.entry.KindEnv
import dev.keliver.nav.entry.RevealAnswers
import kotlin.coroutines.ContinuationInterceptor
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

/**
 * Renders the top route of [controller]'s back stack. Each stack entry
 * is wrapped in its own `SaveableStateHolder` slot, so a route's
 * `rememberSaveable` state survives a navigate-away-and-back round-trip.
 * State for popped or replaced entries is cleared on the next
 * composition.
 *
 * Wraps the rendered route in a `CompositionLocalProvider` so nested
 * screens can read the controller via [currentKeliverNavController].
 *
 * A back press pops while there is more than one entry, as Navigation's `NavHost` does; at the
 * first entry back goes to the app around this host. A `BackHandler` inside a screen (or a nested
 * host) wins, so a screen can ask before leaving, or block back with `BackHandler {}`. So does a
 * `BackHandler` written after this call; one written before it is not reached while there is an
 * entry to pop. On iOS, on a 0.5 host a swipe from the leading edge runs the newest enabled handler;
 * 0.4 hosts have none. Give a pushed screen a back button too, one that calls [KeliverNavController.pop].
 *
 * ```
 * KeliverNavHost(nav) { route ->
 *     when (route) {
 *         is Route.Home        -> HomeScreen()
 *         is Route.QuoteDetail -> QuoteDetailScreen(route.id)
 *     }
 * }
 * ```
 *
 * Retained by default where it can be: when the app provides [LocalKeliverNavDefaults] (frames from
 * code that knows its schema), screens below the top stay composed and hidden, with the frame this
 * host supports ([defaultKeliverNavRetention]); without them only the top is composed, as before.
 * Pass `retention = null` to the other overload to turn retention off for one host. A host nested
 * in a screen of another (tabs, a flow) does not inherit the defaults: it retains only if that
 * screen provides [LocalKeliverNavDefaults] again or passes a retention. See [KeliverNavDefaults]
 * for what retention changes for a screen's effects.
 */
@OptIn(ExperimentalKeliverNavApi::class)
@Composable
public fun <R : Any> KeliverNavHost(
  controller: KeliverNavController<R>,
  content: @Composable (R) -> Unit,
) {
  KeliverNavHost(controller, defaultKeliverNavRetention(), content)
}

/**
 * [KeliverNavHost] with a retained back stack: with [retention], up to its depth of entries below
 * the top stay composed and hidden by its [KeliverNavFrame], so [KeliverNavController.pop] to one of
 * them composes nothing in the guest and creates nothing on the host: the frame shows the native
 * tree the host already has. Hidden entries see [KeliverNavEntryLifecycle.Hidden] through
 * [keliverNavEntryLifecycle] and [LaunchedWhileVisible], and their `BackHandler`s are disabled.
 * With [retention] null (or depth 0) this is the plain [KeliverNavHost]: only the top entry is
 * composed. See [KeliverNavRetention] for what retention costs and does not change.
 *
 * With a [KeliverNavHostFrame], a system back press over an entry with no enabled `BackHandler` is
 * shown by the host in the frame of the press, and the controller is then popped to the entry the
 * host shows (see [KeliverNavHostFrame] for the protocol and its conflict rules). This host's own
 * handler takes the presses the platform host does not (one without a back dispatcher for the
 * container, the bottom of the retained window); an app that already writes
 * `BackHandler(enabled = nav.canPop) { nav.pop() }` can delete it, or keep it: one press still pops
 * once.
 *
 * Retention changes nothing about saving: [rememberKeliverNavController] saves the stack and each entry's
 * `rememberSaveable` state, so after a rotation or a process death on Android the same screen shows, with
 * or without retention. Only the top is composed then; the ones below it when back reaches them.
 *
 * NF3: with a retention of depth 1 or more, the route being prepared
 * ([KeliverNavController.prepare], usually from the host's press signal through [prepareOnPress]) is
 * composed hidden while the finger is down, and [KeliverNavController.navigate] to it shows that
 * composition. See [KeliverNavPreparedStack] for what preparing does to a screen's effects.
 */
@ExperimentalKeliverNavApi
@Composable
public fun <R : Any> KeliverNavHost(
  controller: KeliverNavController<R>,
  retention: KeliverNavRetention?,
  content: @Composable (R) -> Unit,
) {
  KeliverNavHost(controller, retention, entryRetention = { KeliverNavEntryRetention.Retain }, content)
}

/**
 * [KeliverNavHost] with a per-route choice of how a covered screen is kept ([entryRetention]):
 * [KeliverNavEntryRetention.Retain] (the default: kept composed within
 * the depth), [KeliverNavEntryRetention.Dispose] (left as without retention, its saved state kept)
 * or [KeliverNavEntryRetention.Discard] (left, and its saved state dropped: back shows it new).
 * [KeliverNavEntryRetention.Discard] applies with [retention] null too.
 *
 * [entryRetention] is called at every composition of the host, not once when a screen is covered,
 * so make it a pure function of the route: an answer that changes with state applies at once, and a
 * hidden screen it no longer retains is disposed (or discarded) at that composition.
 *
 * ```
 * KeliverNavHost(nav, defaultKeliverNavRetention(), entryRetention = { route ->
 *   when (route) {
 *     is Route.EnterPin -> KeliverNavEntryRetention.Discard
 *     is Route.Map -> KeliverNavEntryRetention.Dispose
 *     else -> KeliverNavEntryRetention.Retain
 *   }
 * }) { route -> … }
 * ```
 */
@Suppress("ktlint:compose:content-slot-reused") // A per-route factory, called per entry in its own state provider.
@ExperimentalKeliverNavApi
@Composable
public fun <R : Any> KeliverNavHost(
  controller: KeliverNavController<R>,
  retention: KeliverNavRetention?,
  entryRetention: (R) -> KeliverNavEntryRetention,
  content: @Composable (R) -> Unit,
) {
  @OptIn(ExperimentalKeliverNavApi::class)
  KeliverNavHostImpl(controller, retention, entryRetention, null, content)
}

/**
 * [KeliverNavHost] with [kinds] (NF5 B2, docs/nf5-b2/DESIGN.md): destinations that can be prepared before their tap
 * and bound in place at it. A kind's route is handled **before** [content] is called, when the host can show it from a
 * prepared entry: the host has a retention whose frame is a [KeliverNavKindFrame], depth 1 or more, and declares
 * `keliver.nav.retainedContainer@2`. Otherwise (an older host, the browser editor, a retention of depth 0) [content]
 * runs for every route and the kind's `Destination(route)` composes its screen inline, with no extra widget emitted:
 * the kinds change nothing. A route whose kind has nothing prepared (or only an entry still being prepared) is composed
 * inline too, as the tap's own composition.
 *
 * Retention is the default's ([defaultKeliverNavRetention]); use the overload with `retention` and `entryRetention` to pass
 * them. Without kinds (`KeliverNavKinds()` with none, or the other overloads) the host is exactly the plain one.
 */
@ExperimentalKeliverNavApi
@Composable
public fun <R : Any> KeliverNavHost(
  controller: KeliverNavController<R>,
  kinds: KeliverNavKinds<R>,
  content: @Composable (R) -> Unit,
) {
  KeliverNavHostImpl(controller, defaultKeliverNavRetention(), { KeliverNavEntryRetention.Retain }, kinds, content)
}

/** [KeliverNavHost] with a retention, a per-route [entryRetention] and [kinds]. [kinds] is not null, so `KeliverNavHost(nav, null)` still resolves to the retention overload. */
@Suppress("ktlint:compose:content-slot-reused") // A per-route factory, called per entry in its own state provider.
@ExperimentalKeliverNavApi
@Composable
public fun <R : Any> KeliverNavHost(
  controller: KeliverNavController<R>,
  retention: KeliverNavRetention?,
  entryRetention: (R) -> KeliverNavEntryRetention,
  kinds: KeliverNavKinds<R>,
  content: @Composable (R) -> Unit,
) {
  KeliverNavHostImpl(controller, retention, entryRetention, kinds, content)
}

/**
 * Prepares [kind] (NF5 B2): once this is composed, [controller] composes the kind's screen, hidden, one call per frame, so
 * that a [KeliverNavController.navigate] to one of its routes binds the route to it in place. Call it where the kind's tap
 * target is, once the data it shows is there. One entry per kind (and at most two kinds at once, a park included); an entry
 * that is parked after a visit is the prepared one again. Does nothing where the host has no kinds active (see [KeliverNavHost]).
 * Leaving the composition does not drop the entry: [KeliverNavController.discard] does.
 *
 * It prepares **once**, when it enters the composition. A kind whose entry was dropped (a tap during its preparation, a park
 * check that disposed it, `discard`, `replaceAll`) stays unprepared for as long as the calling screen stays composed, and the
 * next tap composes inline, **unless a [KeliverNavIdle] is the controller's gate**: it prepares the kind again at the next
 * quiet period, a bounded number of times. The effects, in the kind's content, of a
 * `DisposableEffect`, a `SideEffect` or another `KeliverNavPrepare` run at prepare time (see [KeliverNavKind]).
 *
 * **Loads start at the show, not at the prepare.** The kind's coroutines (`LaunchedEffect`, `produceState`,
 * `collectAsState`) are held while its entry is the shell, and start one guest frame after the bind has applied; so,
 * unlike NF3's [KeliverNavController.prepare] (which composes a route and lets its effects run on touch-down), a prepared
 * kind starts no request before the tap, and none later than a fresh open would. Write the load keyed on the route
 * (`route?.let { LaunchedEffect(it) { … } }`), put "screen viewed" in `LaunchedOnceShown` (once per visit), and expect an
 * effect that outlives the visit to make the park check dispose the entry. When the preparation runs is the
 * [KeliverNavController.preparationGate]'s: the default is at once.
 *
 * After a rotation or a process death a screen that was prepared comes back with its `rememberSaveable` values and its inner
 * [KeliverNavHost]s', but not with what a `rememberSaveableStateHolder` of the app's own held in it: the guest's log says so once.
 */
@ExperimentalKeliverNavApi
@Composable
public fun <R : Any> KeliverNavPrepare(controller: KeliverNavController<R>, kind: KeliverNavKind<R, *>) {
  val owner = LocalKeliverNavEntry.current
  val lifecycle = LocalKeliverNavEntryLifecycle.current
  DisposableEffect(controller, kind, owner, lifecycle) {
    controller.kindController.reportInactiveOnce(fromPrepare = true)
    val wanted = controller.kindController.want(kind, owner, lifecycle)
    onDispose { controller.kindController.unwant(wanted) }
  }
}

@Suppress("ktlint:compose:content-slot-reused") // A per-route factory, called per entry in its own state provider.
@OptIn(ExperimentalKeliverNavApi::class, ExperimentalKeliverHostFeaturesApi::class, InternalComposeApi::class, KeliverNavTestingApi::class)
@Composable
private fun <R : Any> KeliverNavHostImpl(
  controller: KeliverNavController<R>,
  retention: KeliverNavRetention?,
  entryRetention: (R) -> KeliverNavEntryRetention,
  kinds: KeliverNavKinds<R>?,
  content: @Composable (R) -> Unit,
) {
  val stateHolder = rememberEntryStateHolder()
  val currentEntryRetention by rememberUpdatedState(entryRetention)

  // NF5 B2: kinds are active only where the container can declare entry states: a retention with a kind frame (depth 1
  // or more) on a host that declares retainedContainer@2. The decision is made in the composition (a plain write), so a
  // KeliverNavPrepare below it sees it.
  val kindController = controller.kindController
  val kindFrame = retention?.frame as? KeliverNavKindFrame
  val kindsActive = kinds != null && kinds.kinds.isNotEmpty() && kindFrame != null && retention.depth > 0 &&
    KeliverHostFeatures.NAV_RETAINED_CONTAINER_2 in LocalHostFeatures.current
  kindController.kinds = if (kindsActive) kinds else null
  val features = LocalHostFeatures.current
  val declared = kinds != null && kinds.kinds.isNotEmpty()
  val reason = if (declared && !kindsActive) inactiveKindsReason(retention, LocalKeliverNavDefaults.current, features) else null
  kindController.inactiveReason = reason?.message
  kindController.inactiveOnlyWhenPreparing = reason?.onlyWhenPreparing == true
  if (reason != null) kindController.reportInactiveOnce(fromPrepare = false)
  if (kindsActive && kindFrame != null) {
    val scope = rememberCoroutineScope()
    val loopContext = LocalKeliverNavEntryLoopContext.current
    val applier = currentComposer.applier
    kindController.env = remember(scope, loopContext, applier, kindFrame, stateHolder) {
      KindEnv(
        applier = applier,
        loopContext = loopContext ?: { scope.coroutineContext },
        effects = scope.coroutineContext[ContinuationInterceptor] as? CoroutineDispatcher ?: Dispatchers.Unconfined,
        frame = kindFrame,
        stateHolder = stateHolder,
      )
    }
    KindDriver(kindController)
  } else {
    kindController.env = null
  }
  // NF5 B4: the reveal's wire, only where the frame carries it and the host declares keliver.nav.reveal@1 (with
  // retainedContainer@2, which kindsActive already needs). Anywhere else nothing is attached, and the container is emitted
  // as it always was.
  val revealFrame = kindFrame as? KeliverNavRevealFrame
  val revealHook = if (kindsActive && revealFrame != null && KeliverHostFeatures.NAV_REVEAL_1 in LocalHostFeatures.current) {
    // The kinds object is made anew by a caller that writes `KeliverNavKinds(...)` in its content: read through the latest, never a key
    // (a new key would attach a new engine and lose the outstanding token).
    val latestKinds by rememberUpdatedState(kinds)
    remember(controller, revealFrame) {
      val engine = controller.attachRevealChannel(NoRevealChannel)
      // The wire starts with the first marked row of any kind (Modifier.revealsPrepared): an app with kinds that marks nothing
      // sends what it sent without the reveal (a reveal can only come from a marked row, so the first mark subsumes the first reveal).
      // Derived: the answer's commit changes what the engine holds and not the words, so it does not recompose the stack again.
      val words = derivedStateOf(structuralEqualityPolicy()) { RevealWireCodec.text(engine.wire) }
      RevealStackHook(
        revealFrame,
        KeliverNavRevealEvents(engine),
        wire = { words.value },
        started = { latestKinds?.kinds?.any { it.revealMarked } == true },
      )
    }
  } else {
    null
  }
  if (kindsActive) RevealAnswers(kindController)

  // Discard: a covered entry's saved state goes too. Runs after the composition that removed the
  // entry's composition (which saved its state on the way out), so that state is dropped.
  val entries = controller.entries.toList()
  SideEffect {
    for (i in 0 until entries.lastIndex) {
      if (currentEntryRetention(entries[i].route) == KeliverNavEntryRetention.Discard) {
        stateHolder.removeState(entries[i].id)
      }
    }
  }

  // NF3: the entry composed ahead of its tap (KeliverNavController.prepare); only with a retention,
  // whose frame hides it.
  val prepared = if (retention == null || retention.depth == 0) null else controller.prepared

  // Track which entry ids the host has provided state slots for; when
  // an id leaves the stack (popped / replaced), reclaim its slot. A prepared entry has a slot too,
  // reclaimed when its press is cancelled.
  val seenIds = remember { mutableSetOf<Long>() }
  val currentIds = entries.map { it.id }.toSet() + listOfNotNull(prepared?.id) + kindController.preparedIds()
  DisposableEffect(currentIds) {
    (seenIds - currentIds).forEach { stateHolder.removeState(it) }
    seenIds.clear()
    seenIds.addAll(currentIds)
    onDispose { /* SaveableStateHolder cleans itself up when the host leaves the tree. */ }
  }

  // Back pops while there is more than one entry, as Navigation's NavHost does. Composed before the entries, so a
  // BackHandler inside a screen (or a nested host's) registers later and wins.
  BackHandler(enabled = controller.canPop) { controller.pop() }

  CompositionLocalProvider(LocalKeliverNavController provides controller) {
    if (retention == null || retention.depth == 0) {
      val top = entries.last()
      stateHolder.SaveableStateProvider(top.id) {
        // A nested host retains only if its screen provides defaults again (see KeliverNavDefaults).
        CompositionLocalProvider(LocalKeliverNavEntry provides top, LocalKeliverNavDefaults provides null) {
          NestedSavedState { content(top.route) }
        }
      }
    } else {
      RetainedEntries(
        items = entries,
        keyOf = { it.id },
        retention = retention,
        content = { entry ->
          val kindEntry = entry.kindEntry
          if (kindsActive && kindEntry != null) {
            // A kind's entry: its content is another composition's (the entry's own), rooted under the node the frame
            // emits; this slot only remembers the locals that composition reads and disposes it with the slot.
            CompositionLocalProvider(LocalKeliverNavEntry provides entry, LocalKeliverNavDefaults provides null) {
              KindContentHost(kindController, kindEntry)
            }
          } else {
            stateHolder.SaveableStateProvider(entry.id) {
              CompositionLocalProvider(LocalKeliverNavEntry provides entry, LocalKeliverNavDefaults provides null) {
                NestedSavedState { content(entry.route) }
              }
            }
          }
        },
        idOf = { it.id.toString() },
        onHostBack = { controller.popToEntry(it.id) },
        liveItems = { controller.entries.toList() },
        retainable = { currentEntryRetention(it.route) == KeliverNavEntryRetention.Retain },
        prepared = prepared,
        kindAhead = if (kindsActive) kindController.prepared.map { it.nav } else emptyList(),
        kindEmit = if (kindsActive && kindFrame != null) {
          { item, id, state, hostBack, entryContent -> KindEntryEmit(kindFrame, item, id, state, hostBack, revealHook?.started?.invoke() == true, entryContent) }
        } else {
          null
        },
        reveal = revealHook,
      )
    }
  }

  // Composed AFTER every slot, so it is forgotten BEFORE them: a prepared or parked entry the host still holds is dropped
  // for HostLeft here, not for NotKept by its slot's own disposal.
  if (kindsActive && kindFrame != null) {
    DisposableEffect(controller) {
      onDispose {
        kindController.discardAll(KeliverNavDropReason.HostLeft)
        kindController.reveal?.close()
        kindController.reveal = null
      }
    }
  }
}

/**
 * `CompositionLocal` carrying the current [KeliverNavController]. Type
 * is erased to `KeliverNavController<*>?` because Compose
 * `CompositionLocal`s don't carry a generic parameter; adopters should
 * use the typed [currentKeliverNavController] accessor instead of
 * reading `LocalKeliverNavController.current` directly.
 *
 * `@PublishedApi internal` because the typed accessor is inline +
 * reified — adopters never reference this directly.
 */
@PublishedApi
internal val LocalKeliverNavController: ProvidableCompositionLocal<KeliverNavController<*>?> =
  staticCompositionLocalOf { null }

/**
 * Read the current [KeliverNavController] from the nearest enclosing
 * [KeliverNavHost]. Type parameter [R] is the adopter's route type
 * (typically a sealed interface).
 *
 * ```
 * @Composable
 * fun HomeScreen() {
 *     val nav = currentKeliverNavController<Route>()
 *     Button(onClick = { nav.navigate(Route.QuoteDetail("42")) }) {
 *         Text("Open 42")
 *     }
 * }
 * ```
 *
 * Throws an [IllegalStateException] if called outside a
 * [KeliverNavHost]'s composition.
 */
@Composable
@Suppress("UNCHECKED_CAST")
public inline fun <reified R : Any> currentKeliverNavController(): KeliverNavController<R> {
  val controller = LocalKeliverNavController.current
    ?: error(
      "No KeliverNavController in this composition. Wrap your screen " +
        "tree in KeliverNavHost { … } at the top of the @Composable that " +
        "owns navigation.",
    )
  return controller as KeliverNavController<R>
}

/** Why a host that declared kinds has none active, as the debug message says it ([onlyWhenPreparing]: see [dev.keliver.nav.entry.KindController.inactiveOnlyWhenPreparing]). */
internal class InactiveKinds(val message: String, val onlyWhenPreparing: Boolean = false)

/**
 * Kinds are declared and cannot be active: what is wrong and the fix, or null where inline is right. A host that declares no
 * feature at all (the browser editor, any composition not bound to a host, a host older than features) says nothing, because
 * the kinds' inline path is what runs there and is correct; nothing is reported on the editor's device route.
 */
@OptIn(ExperimentalKeliverNavApi::class, ExperimentalKeliverHostFeaturesApi::class)
internal fun inactiveKindsReason(
  retention: KeliverNavRetention?,
  defaults: KeliverNavDefaults?,
  features: Set<String>,
): InactiveKinds? {
  if (features.isEmpty()) return null
  val prefix = "kinds are declared but can never be active, so every route is composed inline at its tap: "
  val frameFix = "provide LocalKeliverNavDefaults with KeliverNavDefaults(hostFrame = CoreKeliverNavFrame) (dependency keliver-nav-core-frame)"
  val host = InactiveKinds(
    prefix + "this host does not declare keliver.nav.retainedContainer@2 (its features: ${features.sorted()}). " +
      "Fix: run the bundle on a 0.5 host, or leave kinds out for this host.",
  )
  if ((defaults != null && defaults.depth == 0) || (retention != null && retention.depth == 0)) {
    return InactiveKinds(prefix + "the retention's depth is 0, so nothing is kept. Fix: use a depth of 1 or more (KeliverNavDefaults.depth, KeliverNavRetention).")
  }
  if (retention == null) {
    // No retention was provided at all: an app with preparation off is like that, so only a KeliverNavPrepare says it.
    return if (defaults == null) {
      InactiveKinds(prefix + "no frame: there is no retention. Fix: $frameFix.", onlyWhenPreparing = true)
    } else {
      host
    }
  }
  val frame = retention.frame
  if (frame !is KeliverNavKindFrame) {
    // The defaults fell back to their plain frame because the host lacks the container: the host is what is missing.
    if (defaults?.hostFrame is KeliverNavKindFrame) return host
    return InactiveKinds(
      prefix + "the frame (${frame::class.simpleName}) is not a KeliverNavKindFrame. Fix: use CoreKeliverNavFrame " +
        "(keliver-nav-core-frame), or a frame that implements KeliverNavKindFrame.",
    )
  }
  return host
}
