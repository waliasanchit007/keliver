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
package dev.keliver.nf5.b1

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalContext
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ShouldPauseCallback
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.currentComposer
import androidx.compose.runtime.currentCompositionLocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.keliver.compose.BackHandler
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.gatea.compose.ExtraRetained
import dev.keliver.compose.gatea.compose.ExtraRetainedEntry
import dev.keliver.compose.ui.Modifier
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope

/** A destination kind (3.4): rebindable, with the `unbound` route its shell is composed for. */
public class B1Kind<R : Any>(
  public val id: String,
  public val unbound: R,
  public val revealable: Boolean = true,
)

/**
 * What the spike's controller needs from its guest: where an entry's recomposer runs ([loopScope],
 * a scope with the guest's frame clock), where released effects run ([effects]), and whether a
 * Prepared entry's first composition is sliced ([sliced]: pausable, one [B1Nav.slice] at a time).
 */
public class B1Env(
  public val loopScope: () -> CoroutineScope,
  public val effects: CoroutineDispatcher,
  public val sliced: Boolean = true,
  /**
   * NF5 B1 lazy creation (SECTIONS.md, "Lazy creation"): a Prepared entry's section compositions are
   * created at their own call ([SectionSet.sliceNext]), not all when the chrome is applied.
   */
  public val lazySections: Boolean = false,
)

/** One entry. A kind's entry is rebindable: its [route] and [epoch] change in place (bind, park). */
public class B1NavEntry<R : Any> internal constructor(
  public val id: String,
  public val kind: B1Kind<R>?,
  route: R,
  epoch: Int,
) {
  public var route: R by mutableStateOf(route)
    internal set

  /** Incremented in the same snapshot as every route change (prepare, bind, park): I14. */
  public var epoch: Int by mutableIntStateOf(epoch)
    internal set

  /** First shows in the current visit ([B1Nav.revealLive] for a revealed bind, else the bind). */
  public var visitShows: Int by mutableIntStateOf(0)
    internal set

  public var composition: EntryComposition? = null
    internal set

  /** The entry's sections (NF5 B1 sections): each its own composition, created with the chrome. Null: not sectioned. */
  public var sections: SectionSet? = null
    internal set

  /** The entry's recomposer's change count when it last became Prepared (the debug counter's base). */
  internal var preparedBase = 0L

  internal var parkPending = false

  /** The compositions that have composed the park (the chrome and each section): the park check waits for all. */
  internal val parkReported = HashSet<Any>()

  /** Every composition of the entry: the chrome first, then the sections in index order. */
  public fun compositions(): List<EntryComposition> = listOfNotNull(composition) + sections?.compositions.orEmpty()

  /** Whether the entry's preparation is unfinished: the chrome or a registered section not yet composed and applied. */
  internal fun preparationUnfinished(): Boolean = composition?.isComplete == false || sections?.hasPending() == true

  internal fun releaseAll() {
    composition?.held?.release()
    sections?.release()
  }

  internal fun holdAll() {
    composition?.held?.hold()
    sections?.hold()
  }

  internal fun disposeAll() {
    sections?.dispose()
    sections = null
    composition?.dispose()
    composition = null
  }

  internal fun changeCount(): Long = compositions().sumOf { it.recomposer.changeCount }
}

/** The reveal a token started: the stack as it was at `reveal(t)` (3.2). */
internal class RevealRecord(
  val token: Int,
  val entryId: String,
  val kindId: String?,
  val stack: List<String>,
) {
  var answered by mutableStateOf(false)
  var cancelled by mutableStateOf(false)
}

/**
 * NF5 B1's stand-in for keliver-nav's (B) (3.4, 3.2), in test and bench code: a stack of routes, at
 * most one Prepared or parked entry per kind, bind and park in place with an epoch, and the guest's
 * half of the reveal protocol: [onHostEvent] handles `reveal(t)`, `cancelReveal(t)`, `revealLive(t)`
 * and NF1's host back; [B1Stack] emits the entries with their states and epochs, and the answers.
 */
public class B1Nav<R : Any>(
  start: R,
  private val kindOf: (R) -> B1Kind<R>?,
) {
  private var nextId = 0
  public val stack: MutableList<B1NavEntry<R>> = mutableStateListOf(newEntry(start, kindOf(start), epoch = 1))

  /** Prepared or parked entries, at most one per kind, in the order they were made. */
  public val prepared: MutableList<B1NavEntry<R>> = mutableStateListOf()

  /** NF1: host backs handled (the container's `backHandled`). */
  public var backHandled: Int by mutableIntStateOf(0)
    private set

  internal var record: RevealRecord? by mutableStateOf(null)
  internal val answers = mutableStateListOf<RevealAnswer>()
  internal var ack: Pair<Int, Map<String, Int>> by mutableStateOf(0 to emptyMap())

  /**
   * B1's finding (docs/nf5-b1/README.md, "Coalesced park"): a parked entry is bound only once its
   * park has been COMPOSED (its content recomposed with the `unbound` route, which drops the visit's
   * item-dependent state). A park and a bind that coalesce into one composition would recompose
   * `Detail(1)` straight into `Detail(3)`, and state remembered without the route as a key (as
   * `produceState(null, id)` remembers its value) would show item 1's data under item 3. With the rule
   * such a tap composes fresh. False only to show the hazard in a test.
   */
  public var bindOnlyComposedParks: Boolean = true

  /** Debug and test: how many entries were disposed at a park because an effect from the visit lived on. */
  public var leakedParks: Int = 0
    private set
  public var parks: Int = 0
    private set

  /** Debug: a guest-side log of what the protocol did, for tests. */
  public val log: MutableList<String> = mutableListOf()

  internal fun newEntry(route: R, kind: B1Kind<R>?, epoch: Int = 1): B1NavEntry<R> =
    B1NavEntry("e${nextId++}", kind, route, epoch)

  public fun entryById(id: String): B1NavEntry<R>? = stack.firstOrNull { it.id == id } ?: prepared.firstOrNull { it.id == id }

  /** Composes [kind]'s shell, hidden (Prepared, epoch e): the idle policy calls this (B3). */
  public fun prepare(kind: B1Kind<R>) {
    if (prepared.any { it.kind === kind }) return
    prepared += newEntry(kind.unbound, kind, epoch = 1)
  }

  /** Drops [kind]'s Prepared or parked entry (a memory trim, B3's policy): its composition is disposed. */
  public fun discard(kind: B1Kind<R>) {
    val entry = prepared.firstOrNull { it.kind === kind } ?: return
    log += "discard ${entry.id}"
    prepared.remove(entry)
    entry.disposeAll()
  }

  /** The Prepared entry still being composed in slices, if any (its chrome or one of its sections). */
  public fun slicing(): B1NavEntry<R>? = prepared.firstOrNull { it.preparationUnfinished() }

  /**
   * One slice of the Prepared entry being composed; true when none is left to slice. A sectioned
   * entry is prepared in CALLS: the chrome first (which registers the sections), then one section
   * per call (NF5 B1 sections).
   */
  public fun slice(shouldPause: ShouldPauseCallback): Boolean {
    val entry = slicing() ?: return true
    val chrome = entry.composition!!
    if (!chrome.isComplete) {
      if (!chrome.slice(shouldPause)) return false
    } else {
      entry.sections!!.sliceNext(shouldPause)
    }
    return slicing() == null
  }

  /**
   * Pushes [route]. A kind whose entry is Prepared and complete BINDS it in place: same id and
   * composition, route and epoch changed in one snapshot, its effects released. One still being
   * sliced is dropped (a tap during a slice) and the route is composed fresh.
   */
  public fun navigate(route: R) {
    val kind = kindOf(route)
    val ready = if (kind == null) null else prepared.firstOrNull { it.kind === kind }
    if (ready != null && ready.preparationUnfinished()) {
      log += "tap during a slice: ${ready.id} dropped"
      prepared.remove(ready)
      ready.disposeAll()
    } else if (ready != null && ready.parkPending && bindOnlyComposedParks) {
      log += "park not composed yet: ${ready.id} dropped"
      prepared.remove(ready)
      ready.disposeAll()
    } else if (ready != null) {
      prepared.remove(ready)
      ready.route = route
      ready.epoch++
      ready.visitShows = 0
      ready.releaseAll()
      stack += ready
      // A revealed bind counts its first show at revealLive (3.3); any other bind, now.
      if (record?.let { it.entryId == ready.id && !it.answered && !it.cancelled } != true) ready.visitShows++
      return
    }
    val fresh = newEntry(route, kind)
    fresh.visitShows = 1
    stack += fresh
  }

  public fun pop(): Boolean {
    if (stack.size <= 1) return false
    park(stack.removeAt(stack.lastIndex))
    return true
  }

  /**
   * A popped kind entry is PARKED (route = unbound, epoch + 1, effects held again) unless the kind
   * already has a Prepared or parked entry; the park check (3.3) runs once its content recomposed for
   * the park, and disposes it if an effect from the visit is still alive. Other entries are dropped.
   * Returns whether the entry stays in the container.
   */
  private fun park(entry: B1NavEntry<R>): Boolean {
    val kind = entry.kind
    if (kind == null || prepared.any { it.kind === kind }) {
      entry.disposeAll()
      return false
    }
    entry.route = kind.unbound
    entry.epoch++
    entry.holdAll()
    entry.parkPending = true
    entry.parkReported.clear()
    entry.preparedBase = entry.changeCount()
    prepared += entry
    parks++
    return true
  }

  /**
   * The park check, from each composition's first composition of the parked content (a SideEffect in
   * it): it runs once the chrome AND every section have composed the park, over all their coroutines.
   */
  internal fun parkComposed(entry: B1NavEntry<R>, who: Any) {
    if (!entry.parkPending) return
    entry.parkReported += who
    if (entry.parkReported.size < entry.compositions().size) return
    entry.parkPending = false
    entry.parkReported.clear()
    val perComposition = entry.compositions().map { it.liveCoroutines() }
    val live = perComposition.sum()
    if (live > 0) {
      log += "park check: ${entry.id} disposed, $live coroutines from the visit alive (chrome, sections: $perComposition)"
      leakedParks++
      prepared.remove(entry)
    }
    entry.preparedBase = entry.changeCount()
  }

  /** The recompose-when-read hazard's debug counter (3.7): recompositions of Prepared entries since they became Prepared. */
  public fun preparedRecompositions(): Long = prepared.sumOf { it.changeCount() - it.preparedBase }

  /** An event the host sent through the container's `onBack(String)`. */
  public fun onHostEvent(event: String) {
    val parts = event.split(':')
    when (parts[0]) {
      "back" -> hostBack(parts[1])
      "reveal" -> reveal(parts[1].toInt(), parts[2], parts.getOrNull(3))
      "cancel" -> cancelReveal(parts[1].toInt())
      "live" -> revealLive(parts[1].toInt())
    }
  }

  /** NF1: the host showed the entry [id]; pop to it (a stale view drops the press). */
  private fun hostBack(id: String) {
    backHandled++
    val index = stack.indexOfFirst { it.id == id }
    if (index < 0 || index == stack.lastIndex) return
    while (stack.size > index + 1) park(stack.removeAt(stack.lastIndex))
  }

  /** `reveal(t)`: records the stack as it is, before the click that follows in the same task. */
  private fun reveal(token: Int, entryId: String, kindId: String?) {
    log += "reveal $token $entryId"
    record = RevealRecord(token, entryId, kindId ?: entryById(entryId)?.kind?.id, stack.map { it.id })
  }

  /**
   * `cancelReveal(t)` (3.2, H2/M1): undoes token t's navigation only while it is in effect (the
   * stack still holds what t's click pushed on top of the recorded one), parking or disposing each
   * entry as a pop does; then acks, with an `e_ack` per entry the cancel left in the container.
   */
  private fun cancelReveal(token: Int) {
    val rec = record?.takeIf { it.token == token }
    val eAck = LinkedHashMap<String, Int>()
    if (rec != null) {
      val now = stack.map { it.id }
      if (now.size > rec.stack.size && now.subList(0, rec.stack.size) == rec.stack) {
        while (stack.size > rec.stack.size) {
          val popped = stack.removeAt(stack.lastIndex)
          if (park(popped)) eAck[popped.id] = popped.epoch
        }
      }
      entryById(rec.entryId)?.let { eAck[it.id] = it.epoch }
      if (!rec.answered) rec.cancelled = true
    }
    log += "cancel $token acked ${eAck.entries.joinToString { "${it.key}=${it.value}" }}"
    ack = token to eAck
  }

  /** `revealLive(t)`: the revealed entry went live on the host; the visit's first show counts now. */
  private fun revealLive(token: Int) {
    val rec = record?.takeIf { it.token == token } ?: return
    val entry = stack.lastOrNull()?.takeIf { it.id == rec.entryId } ?: return
    entry.visitShows++
  }

  /** The answer the composition after `reveal(t)` gives (3.2), from the stack as it is then. */
  internal fun answerFor(rec: RevealRecord): RevealAnswer {
    if (rec.cancelled) return RevealAnswer.decline(rec.token, RevealAnswer.CANCELLED)
    val now = stack.map { it.id }
    if (now.size <= rec.stack.size || now.subList(0, rec.stack.size) != rec.stack) {
      return RevealAnswer.decline(rec.token, RevealAnswer.NO_NAVIGATION)
    }
    val top = stack.last()
    return if (top.kind != null && top.kind.id == rec.kindId) {
      RevealAnswer.bind(rec.token, top.id)
    } else {
      RevealAnswer.decline(rec.token, RevealAnswer.OTHER_KIND)
    }
  }

  internal fun answered(rec: RevealRecord, answer: RevealAnswer) {
    if (rec.answered) return
    rec.answered = true
    answers += answer
    while (answers.size > B1Wire.MAX_ANSWERS) answers.removeAt(0)
    log += "answer ${answer.token} ${if (answer.bind) "Bind" else "Decline"}(${answer.arg})"
  }
}

/**
 * The guest's container (3.4 on gate A's `ExtraRetained`): Prepared and parked entries first, then
 * the stack; each kind's entry composed by its own [EntryComposition]; the control entry last. The
 * app's root back handler pops the stack (the guest's own back, below the host's).
 */
@Suppress("ktlint:compose:modifier-missing-check") // a spike's root container: it fills its parent
@Composable
public fun <R : Any> B1Stack(nav: B1Nav<R>, env: B1Env, content: @Composable (R) -> Unit) {
  BackHandler(enabled = nav.stack.size > 1) { nav.pop() }
  val rec = nav.record
  val pending = if (rec != null && !rec.answered) nav.answerFor(rec) else null
  if (rec != null && pending != null) SideEffect { nav.answered(rec, pending) }
  val answers = nav.answers.toList() + listOfNotNull(pending)
  val (ackToken, eAck) = nav.ack
  val entries = nav.prepared.map { it to EntryState.Prepared } +
    nav.stack.mapIndexed { i, e -> e to if (i == nav.stack.lastIndex) EntryState.Shown else EntryState.Retained }
  ExtraRetained(backHandled = nav.backHandled, onBack = nav::onHostEvent, modifier = Modifier.fillMaxSize()) {
    for ((index, pair) in entries.withIndex()) {
      val (entry, state) = pair
      key(entry.id) {
        val hostBack = state == EntryState.Shown && index > 0
        val entryKey = B1Wire.entryKey(entry.id, state, entry.epoch, entry.kind?.id)
        if (entry.kind != null) {
          KindEntry(nav, entry, entryKey, hostBack, state, env, content)
        } else {
          ExtraRetainedEntry(key = entryKey, hostBack = hostBack, modifier = Modifier.fillMaxSize()) {
            ExtraRetainedEntry(key = B1Wire.contentEpochKey(entry.epoch), hostBack = false, modifier = Modifier.fillMaxSize()) {
              content(entry.route)
            }
          }
        }
      }
    }
    key("@ctl") {
      ExtraRetainedEntry(key = B1Wire.controlKey(RevealControl(answers.takeLast(B1Wire.MAX_ANSWERS), ackToken, eAck)), hostBack = false) {}
    }
  }
}

/**
 * `Modifier.revealsPrepared(kind)` (3.4), in-band for the spike: the row in [content] is a reveal
 * target for [kind]. Only its own click reveals; a child's (a trailing button's) does not.
 */
@Composable
public fun RevealsPrepared(kind: B1Kind<*>, content: @Composable () -> Unit) {
  ExtraRetainedEntry(key = B1Wire.revealsKey(kind.id), hostBack = false) { content() }
}

private class Locals {
  var value: CompositionLocalContext? by mutableStateOf(null)
}

private class NodeBox {
  var node: Any? = null
}

@Composable
private fun <R : Any> KindEntry(
  nav: B1Nav<R>,
  entry: B1NavEntry<R>,
  entryKey: String,
  hostBack: Boolean,
  state: EntryState,
  env: B1Env,
  content: @Composable (R) -> Unit,
) {
  val applier = currentComposer.applier
  val locals = remember { Locals() }
  val context = currentCompositionLocalContext
  val box = remember { NodeBox() }
  SubcomposedEntry(key = entryKey, hostBack = hostBack, modifier = Modifier.fillMaxSize(), onNode = { box.node = it })
  SideEffect {
    locals.value = context
    if (entry.composition == null) {
      val composition = EntryComposition(applier, box.node!!, env.loopScope(), env.effects)
      entry.composition = composition
      // The entry's sections (if its content has any) are composed by compositions of their own,
      // registered when this one is applied.
      entry.sections = SectionSet(env, applier, prepared = state == EntryState.Prepared)
      val body: @Composable () -> Unit = { ContentRoot(nav, entry, content) }
      if (state == EntryState.Prepared && env.sliced) {
        composition.startPaused({ locals.value }, body)
      } else {
        if (state != EntryState.Prepared) composition.held.release()
        composition.setContentNow({ locals.value }, body)
      }
    }
  }
  DisposableEffect(entry) {
    onDispose {
      entry.disposeAll()
    }
  }
}

/** What a [Section] sees of its entry: the epoch and route (the entry's state), its sections, the park check. */
private class EntrySectionHost<R : Any>(private val nav: B1Nav<R>, private val entry: B1NavEntry<R>) : SectionHost {
  override val epoch: Int get() = entry.epoch
  override val route: Any get() = entry.route
  override val sections: SectionSet? get() = entry.sections
  override val parkPending: Boolean get() = entry.parkPending
  override fun parkComposed(who: Any) = nav.parkComposed(entry, who)
}

/** The content root: ContentEpoch (the epoch its route was composed for) around the app's content. */
@Composable
private fun <R : Any> ContentRoot(nav: B1Nav<R>, entry: B1NavEntry<R>, content: @Composable (R) -> Unit) {
  val epoch = entry.epoch
  val route = entry.route
  val host = remember { EntrySectionHost(nav, entry) }
  if (entry.parkPending) SideEffect { nav.parkComposed(entry, host) }
  CompositionLocalProvider(LocalSectionHost provides host) {
    ExtraRetainedEntry(key = B1Wire.contentEpochKey(epoch), hostBack = false, modifier = Modifier.fillMaxSize()) {
      content(route)
    }
  }
}
