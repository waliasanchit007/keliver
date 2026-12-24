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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job

/** What one composition of an entry is for. S1 has one per entry; sections and a presenter add roles (S2). */
internal enum class CompositionRole { Content, }

/**
 * One entry's content, composed by its OWN recomposer: the guest's frame clock drives it (through
 * [loopScope]), but its effects run in [held], so they do not start while the entry is Prepared or
 * parked (I6). Its changes reach the guest protocol through [EntryApplier], which offsets the main
 * composition's applier to [entryNode].
 *
 * The recomposer's [Recomposer.changeCount] is the recompose-when-read hazard's debug counter.
 */
internal class EntryComposition(
  val role: CompositionRole,
  mainApplier: Applier<*>,
  entryNode: Any,
  /** Runs the recomposer's loop: a scope whose context has the frame clock. */
  loopScope: CoroutineScope,
  /** Where released effects run (the guest's dispatcher). */
  effects: CoroutineDispatcher,
) {
  val held: HeldDispatcher = HeldDispatcher(effects)
  private val effectJob = Job()

  // An exception thrown by an effect must reach the host as on the plain path, where the guest's scope has a
  // CoroutineExceptionHandler that reports it (StandardAppLifecycle). The effect job is a ROOT (it must outlive
  // nothing of the host's, and the park check reads its tree), and a root job leaves a child's exception to the
  // child's own handler, so without one the exception would go to the platform's fallback and this entry's
  // recomposer would stop silently. So the host scope's handler is taken, rather than parenting the job to the
  // host scope's: a parent would cancel the whole guest scope for one entry's failing effect, which is not what
  // the entry's own death should do; it reports, as the plain path does, and the host decides.
  private val handler: CoroutineContext = loopScope.coroutineContext[CoroutineExceptionHandler] ?: EmptyCoroutineContext
  val recomposer: Recomposer = Recomposer(held + effectJob + handler)

  @Suppress("UNCHECKED_CAST")
  private val composition = Composition(EntryApplier(mainApplier as Applier<Any?>, entryNode), recomposer)
  private val loop = EntryLoop(recomposer, loopScope)

  var disposed: Boolean = false
    private set

  /** Composes and applies [content] now, in one go. */
  fun setContent(content: @Composable () -> Unit) {
    composition.setContent(content)
  }

  /** Composes and applies what is invalid in this composition in the caller's task, not in the next frame ([EntryLoop.now]). */
  fun recomposeNow() {
    if (!disposed) loop.now()
  }

  /** The root of this composition's effects: the park check records the coroutines under it. */
  val effectsRoot: Job get() = effectJob

  fun dispose() {
    if (disposed) return
    disposed = true
    composition.dispose()
    recomposer.cancel()
    loop.cancel()
    effectJob.cancel()
  }
}
