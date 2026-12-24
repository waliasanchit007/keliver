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

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.snapshots.Snapshot
import kotlin.coroutines.ContinuationInterceptor
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.launch

/**
 * The loop of an entry's [recomposer]. It recomposes in the guest's frames, as a recomposer does, and it can also be made to
 * recompose [now], in the caller's task: a tap on a row must not wait two frames for the park of the visit before it
 * ([KindController.tryBind]). A `Recomposer` has no call for that, so the loop runs on a dispatcher whose due tasks can be run at
 * once and on a frame clock that can send one frame more; in between, both only pass on what [scope]'s own do, in the same order.
 * All of it on the guest's one thread, as [HeldDispatcher].
 */
internal class EntryLoop(recomposer: Recomposer, private val scope: CoroutineScope) {
  private val tasks = (scope.coroutineContext[ContinuationInterceptor] as? CoroutineDispatcher)?.let(::DueTasks)
  private val clock = scope.coroutineContext[MonotonicFrameClock]?.let { ExtraFrameClock(it, scope) }
  private val job: Job =
    scope.launch((tasks ?: EmptyCoroutineContext) + (clock ?: EmptyCoroutineContext), CoroutineStart.UNDISPATCHED) {
      recomposer.runRecomposeAndApplyChanges()
    }

  /**
   * Recomposes what is invalid, and applies it, before it returns. Nothing happens where the loop cannot run now (it failed, or its
   * scope has neither a dispatcher nor a frame clock of the usual kinds): the caller looks at what it waited for.
   */
  fun now() {
    Snapshot.sendApplyNotifications()
    tasks?.runDue()
    clock?.sendExtraFrame()
  }

  fun cancel() {
    job.cancel()
    clock?.cancel()
  }
}

/** [delegate], whose waiting tasks can be run now ([runDue]). One turn of [delegate] runs one task, in the order they came. */
private class DueTasks(private val delegate: CoroutineDispatcher) : CoroutineDispatcher() {
  private val due = ArrayDeque<Runnable>()

  override fun isDispatchNeeded(context: CoroutineContext): Boolean = delegate.isDispatchNeeded(context)

  override fun dispatch(context: CoroutineContext, block: Runnable) {
    due.addLast(block)
    delegate.dispatch(context, Runnable { due.removeFirstOrNull()?.run() })
  }

  fun runDue() {
    while (true) (due.removeFirstOrNull() ?: return).run()
  }
}

/** The frames of [frames], and one more whenever [sendExtraFrame] asks (at the time of the last one, so no animation moves). */
private class ExtraFrameClock(private val frames: MonotonicFrameClock, private val scope: CoroutineScope) : MonotonicFrameClock {
  private val waiting = BroadcastFrameClock(::ask)
  private var asked = false
  private var request: Job? = null
  private var lastFrame = 0L

  override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R = waiting.withFrameNanos(onFrame)

  /** The first that waits asks [frames] for one frame, at once, so it is in the same frame as if it had asked itself. */
  private fun ask() {
    if (asked) return
    asked = true
    request = scope.launch(start = CoroutineStart.UNDISPATCHED) {
      frames.withFrameNanos {
        asked = false
        lastFrame = it
        waiting.sendFrame(it)
      }
    }
  }

  fun sendExtraFrame() = waiting.sendFrame(lastFrame)

  fun cancel() {
    request?.cancel()
  }
}
