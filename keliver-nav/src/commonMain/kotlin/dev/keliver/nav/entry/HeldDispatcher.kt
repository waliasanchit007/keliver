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

import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable

/**
 * A dispatcher that HOLDS every task while [held] (a Prepared or parked entry's effects do not start,
 * I6) and passes them, in order, to [delegate] once [release]d.
 *
 * R-release (docs/nf5-b2/DESIGN.md 4.2): at a bind the release is [arm]ed and happens after the
 * composition's bind recomposition has APPLIED ([releaseIfArmed], from a `SideEffect` in the
 * composition), so an effect composed for the unbound key is abandoned by that recomposition before
 * it ever starts. At a park [hold] is called in the pop's task.
 */
internal class HeldDispatcher(private val delegate: CoroutineDispatcher) : CoroutineDispatcher() {
  var held: Boolean = true
    private set

  /** A release is waiting for the composition's next applied recomposition. */
  var armed: Boolean = false
    private set

  private val queue = ArrayDeque<Pair<CoroutineContext, Runnable>>()

  /** Tasks waiting for a release. */
  val heldTasks: Int get() = queue.size

  // While held every task is queued, so dispatch is always needed; otherwise the delegate decides (an unconfined
  // delegate runs the task where it is, and must not be asked to dispatch it).
  override fun isDispatchNeeded(context: CoroutineContext): Boolean = held || delegate.isDispatchNeeded(context)

  override fun dispatch(context: CoroutineContext, block: Runnable) {
    if (held) queue.addLast(context to block) else delegate.dispatch(context, block)
  }

  fun hold() {
    held = true
    armed = false
  }

  /** Releases after the composition's next applied recomposition ([releaseIfArmed]). */
  fun arm() {
    armed = true
  }

  /** Releases now if [arm]ed; for a `SideEffect` in the entry's composition. */
  fun releaseIfArmed() {
    if (armed) release()
  }

  fun release() {
    held = false
    armed = false
    while (queue.isNotEmpty()) {
      val (context, block) = queue.removeFirst()
      if (delegate.isDispatchNeeded(context)) delegate.dispatch(context, block) else block.run()
    }
  }
}
