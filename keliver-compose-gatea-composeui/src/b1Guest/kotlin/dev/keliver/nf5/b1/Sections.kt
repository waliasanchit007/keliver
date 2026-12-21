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

import androidx.compose.runtime.Applier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalContext
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ShouldPauseCallback
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.currentCompositionLocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.keliver.compose.gatea.compose.ExtraRetainedEntry
import dev.keliver.compose.ui.Modifier

/*
 * NF5 B1 SECTIONS, first step (docs/nf5-b1/SECTIONS.md). A SPIKE, in the same test and bench source
 * set as the rest of B1: one prepared entry composed as several compositions. The entry's own
 * [EntryComposition] (the "chrome": the fixed labels, the actions and one [Section] placeholder per
 * block) is composed first; each [Section] then has its OWN [EntryComposition] (its own recomposer
 * and held effects, the main applier moved down to the section's node), composed in a call of its own.
 * All of them share the entry's epoch and route (the entry's snapshot state).
 *
 * On the wire a section is a nested entry keyed `@section=<index>` whose first child is its content
 * root `@epoch=N`, the same ContentEpoch marker the entry's own root carries; the host's I14 rule
 * needs EVERY root of the entry at the bound epoch.
 */

/** What a [Section] needs from the entry it is in: its shared epoch and route, and its set of sections. */
public interface SectionHost {
  /** The entry's epoch (snapshot state: a section's content root is composed for the epoch it reads). */
  public val epoch: Int

  /** The entry's route (snapshot state), as the app's own type. */
  public val route: Any

  /** Null once the entry is disposed (its chrome's Sections are forgotten after that). */
  public val sections: SectionSet?

  /** The entry was parked and its park is not yet composed by every composition (the park check waits for all). */
  public val parkPending: Boolean

  /** [who] (the chrome, or a section) has composed the park. */
  public fun parkComposed(who: Any)
}

public val LocalSectionHost = compositionLocalOf<SectionHost?> { null }

/**
 * The sections of one entry: each its own [EntryComposition]. Created with the entry's chrome; the
 * chrome's [Section] calls register theirs when the chrome is applied (a SideEffect), paused in a
 * Prepared entry (then composed one [sliceNext] at a time) and at once otherwise.
 */
public class SectionSet(
  private val env: B1Env,
  private val mainApplier: Applier<*>,
  /** The entry was first composed as Prepared: its sections wait for [sliceNext] instead of composing at once. */
  private val prepared: Boolean,
) {
  private val byIndex = LinkedHashMap<Int, EntryComposition>()

  /** A registered section whose composition is not created yet (lazy creation, [B1Env.lazySections]). */
  private class Registration(val node: Any, val locals: () -> CompositionLocalContext?, val body: @Composable () -> Unit)

  private val lazyPending = LinkedHashMap<Int, Registration>()

  /** The sections' compositions CREATED so far (with lazy creation, fewer than registered until the last call). */
  public val compositions: List<EntryComposition> get() = byIndex.values.toList()

  /** Whether a section is registered and not yet composed and applied (a lazy one not yet created counts). */
  public fun hasPending(): Boolean = lazyPending.isNotEmpty() || byIndex.values.any { !it.isComplete }

  /** How many registered sections are not yet composed and applied, created or not. */
  public fun pendingCount(): Int = lazyPending.size + byIndex.values.count { !it.isComplete }

  internal fun register(index: Int, node: Any, locals: () -> CompositionLocalContext?, body: @Composable () -> Unit) {
    if (index in byIndex || index in lazyPending) return
    if (prepared && env.sliced && env.lazySections) {
      lazyPending[index] = Registration(node, locals, body)
      return
    }
    val c = EntryComposition(mainApplier, node, env.loopScope(), env.effects)
    byIndex[index] = c
    if (prepared && env.sliced) {
      c.startPaused(locals, body)
    } else {
      if (!prepared) c.held.release()
      c.setContentNow(locals, body)
    }
  }

  internal fun unregister(index: Int) {
    lazyPending.remove(index)
    byIndex.remove(index)?.dispose()
  }

  /**
   * One call: the next uncomposed section is composed (to [shouldPause]) and, when complete, applied.
   * With lazy creation its composition (recomposer, job, coroutine) is created here, in this call.
   *
   * Do not touch a map entry after removing it: the JVM's `LinkedHashMap` tolerates it and the guest's JavaScript
   * map throws `ConcurrentModificationException` ("the backing map has been modified after this entry was
   * obtained"). The first version of this method did, and passed every host test; only the QuickJS profile run
   * (`b1sec=1`) found it. A change to this class needs that run, not only the JVM tests.
   */
  public fun sliceNext(shouldPause: ShouldPauseCallback): Boolean {
    val firstKey = lazyPending.keys.firstOrNull()
    if (firstKey != null && byIndex.values.all { it.isComplete }) {
      val r = lazyPending.remove(firstKey)!!
      val c = EntryComposition(mainApplier, r.node, env.loopScope(), env.effects)
      byIndex[firstKey] = c
      c.startPaused(r.locals, r.body)
    }
    val next = byIndex.values.firstOrNull { !it.isComplete } ?: return true
    return next.slice(shouldPause) && !hasPending()
  }

  internal fun release() = byIndex.values.forEach { it.held.release() }

  internal fun hold() = byIndex.values.forEach { it.held.hold() }

  public fun dispose() {
    byIndex.values.forEach { it.dispose() }
    byIndex.clear()
    lazyPending.clear()
  }
}

private class SectionNode {
  var node: Any? = null
}

private class SectionLocals {
  var value: CompositionLocalContext? by mutableStateOf(null)
}

/**
 * One block of an entry's content, composed by its own composition (a call of its own when the entry
 * is prepared). [content] is given the entry's CURRENT route and must derive everything that depends
 * on the bind from it: the section's composition cannot see the enclosing composition's values at the
 * new epoch (a lambda capturing them is the stale-lambda hazard, and here worse: the section would
 * claim the new epoch's content root with the old data). Outside an entry's chrome it is an error.
 */
@Composable
public fun Section(index: Int, modifier: Modifier = Modifier, content: @Composable (route: Any) -> Unit) {
  val host = checkNotNull(LocalSectionHost.current) { "Section outside a sectioned entry" }
  val locals = remember { SectionLocals() }
  val context = currentCompositionLocalContext
  val box = remember { SectionNode() }
  SubcomposedEntry(key = "@section=$index", hostBack = false, modifier = modifier, onNode = { box.node = it })
  SideEffect {
    locals.value = context
    host.sections?.register(index, box.node!!, { locals.value }) {
      val epoch = host.epoch
      val route = host.route
      if (host.parkPending) SideEffect { host.parkComposed(box) }
      ExtraRetainedEntry(key = B1Wire.contentEpochKey(epoch), hostBack = false) {
        content(route)
      }
    }
  }
  DisposableEffect(index) {
    onDispose { host.sections?.unregister(index) }
  }
}
