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
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Delay
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.Job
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
@OptIn(InternalCoroutinesApi::class)
internal class HeldDispatcher(private val delegate: CoroutineDispatcher) :
  CoroutineDispatcher(),
  Delay {
  /**
   * `delay` in an entry's effect: kotlinx asks the dispatcher in the coroutine's context for a [Delay]. This one forwards to
   * the delegate's (a test scheduler's virtual time, a host's timer), else to kotlinx's own default (production's
   * fallback, `setTimeout` on JS), and RESUMES through [dispatch]: a timer that fires while held is queued until
   * [release], as every other task is. (The delegate's own `scheduleResumeAfterDelay` would `resumeUndispatched`,
   * past the hold.) A park's cancellation disposes the timer.
   */
  override fun scheduleResumeAfterDelay(timeMillis: Long, continuation: CancellableContinuation<Unit>) {
    val handle = timer().invokeOnTimeout(timeMillis, Runnable { continuation.resume(Unit) }, continuation.context)
    continuation.invokeOnCancellation { handle.dispose() }
  }

  override fun invokeOnTimeout(timeMillis: Long, block: Runnable, context: CoroutineContext): DisposableHandle =
    timer().invokeOnTimeout(timeMillis, block, context) // a `withTimeout`'s cancellation needs no hold

  /** The delegate's own [Delay], else one that has only the interface's default: kotlinx's `DefaultDelay`. */
  private fun timer(): Delay = delegate as? Delay ?: DefaultTimer

  private object DefaultTimer : Delay {
    override fun scheduleResumeAfterDelay(timeMillis: Long, continuation: CancellableContinuation<Unit>) =
      throw UnsupportedOperationException("only invokeOnTimeout is used")
  }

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

  /** The job of the coroutine this dispatcher is running a task of, now, on this stack; null outside one. */
  var running: Job? = null
    private set

  private fun tracked(context: CoroutineContext, block: Runnable) = Runnable {
    val before = running
    running = context[Job]
    try {
      block.run()
    } finally {
      running = before
    }
  }

  override fun dispatch(context: CoroutineContext, block: Runnable) {
    if (held) queue.addLast(context to block) else delegate.dispatch(context, tracked(context, block))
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
      val task = tracked(context, block)
      if (delegate.isDispatchNeeded(context)) delegate.dispatch(context, task) else task.run()
    }
  }
}
