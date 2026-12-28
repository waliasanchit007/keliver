/*
 * Copyright (C) 2023 Square, Inc.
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
package dev.keliver.treehouse

import app.cash.zipline.Zipline
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import okio.Closeable

/**
 * Manages loading and hot-reloading a series of code sessions.
 *
 * The code host has 4 states:
 *
 *  * `Idle`
 *  * `Starting`: collect code updates, and wait for an `Zipline` to load.
 *  * `Running`: collect code updates, and a `Zipline` is running.
 *  * `Crashed`: collect code updates, but the most recent `Zipline` failed.
 *
 * Transitions between states always occur on the UI dispatcher. These functions initiate state
 * transitions:
 *
 *  * `start()` - transition to `Starting` unless it’s `Starting` or `Running`.
 *  * `stop()` - transition to `Idle` immediately
 *  * `restart()` - transition to `Starting` unless it’s already `Starting`.
 *
 * Other state transitions also occur:
 *
 *  * From `Starting` to `Running` when a `Zipline` finishes loading.
 *  * From `Running` to `Crashed` when a `Zipline` fails.
 *  * From `Running` to `Running` when the `Zipline` is replaced by a hot-reload.
 */
internal abstract class CodeHost<A : AppService>(
  private val dispatchers: TreehouseDispatchers,
  private val appScope: CoroutineScope,
  eventListenerFactory: EventListener.Factory,
  val stateStore: StateStore,
) : Closeable {
  /** Contents that this app is currently responsible for. */
  private val listeners = mutableListOf<Listener<A>>()

  private var state: State<A> = State.Idle()

  /** Updated with [State]. */
  private val mutableZipline = MutableStateFlow<Zipline?>(null)

  val zipline: StateFlow<Zipline?>
    get() = mutableZipline

  private val codeSessionListener = object : CodeSession.Listener<A> {
    /** What the running session failed with, told just before its [onStop]. */
    private var failure: Throwable? = null

    override fun onUncaughtException(codeSession: CodeSession<A>, exception: Throwable) {
      failure = exception
    }

    override fun onStop(codeSession: CodeSession<A>) {
      dispatchers.checkUi()

      codeSession.removeListener(this)
      val failure = this.failure
      this.failure = null

      // If a code session stops while we're still listening to it, it must have crashed.
      val previous = state
      if (previous is State.Running) {
        state = State.Crashed(previous.codeUpdatesScope, failure)
        mutableZipline.value = null
      }
    }

    /** Not listening any more: a crashed screen may restart or stop its app as it is told, before [onStop]. */
    fun forget(codeSession: CodeSession<A>) {
      codeSession.removeListener(this)
      failure = null
    }
  }

  val codeSession: CodeSession<A>?
    get() = state.codeSession

  /**
   * What the newest code failed with, whichever content it was running; null unless this is `Crashed`. Nothing but an update,
   * [start] or [restart] brings code again then. UI dispatcher.
   */
  val crash: Throwable?
    get() = (state as? State.Crashed)?.exception

  private var eventListenerFactory: EventListener.Factory? = eventListenerFactory

  /** Returns a flow that emits a new [CodeSession] each time we should load fresh code. */
  abstract fun codeUpdatesFlow(
    eventListenerFactory: EventListener.Factory,
  ): Flow<CodeSession<A>>

  /** Does nothing once closed. */
  fun start() {
    dispatchers.checkUi()
    val eventListenerFactory = this.eventListenerFactory ?: return

    val previous = state

    if (previous is State.Starting || previous is State.Running) return // Nothing to do.

    // Force a restart if we're crashed.
    previous.codeUpdatesScope?.cancel()

    val codeUpdatesScope = newCodeUpdatesScope()
    state = State.Starting(codeUpdatesScope)
    codeUpdatesScope.collectCodeUpdates(eventListenerFactory)
  }

  /** This function may only be invoked on [TreehouseDispatchers.ui]. */
  fun stop() {
    dispatchers.checkUi()

    val previous = state
    previous.codeUpdatesScope?.cancel()
    previous.codeSession?.let { codeSessionListener.forget(it) }
    previous.codeSession?.stop()

    state = State.Idle()
    mutableZipline.value = null
  }

  /** Does nothing once closed: a crashed screen's restart button can outlive its app. */
  fun restart() {
    dispatchers.checkUi()
    val eventListenerFactory = this.eventListenerFactory ?: return

    val previous = state
    if (previous is State.Starting) return // Nothing to restart.

    previous.codeUpdatesScope?.cancel()
    previous.codeSession?.let { codeSessionListener.forget(it) }
    previous.codeSession?.stop()

    val codeUpdatesScope = newCodeUpdatesScope()
    state = State.Starting(codeUpdatesScope)
    mutableZipline.value = null
    codeUpdatesScope.collectCodeUpdates(eventListenerFactory)
  }

  fun addListener(listener: Listener<A>) {
    dispatchers.checkUi()
    listeners += listener
  }

  fun removeListener(listener: Listener<A>) {
    dispatchers.checkUi()
    listeners -= listener
  }

  override fun close() {
    eventListenerFactory = null // Break a reference cycle.
  }

  /**
   * Runs [block] on the UI dispatcher once every code load of this closed host has ended, after
   * what those loads queued there. Ends the loads that [stop] did not.
   */
  fun whenLoadsEnd(block: () -> Unit) {
    val jobs = loadJobs.toList()
    loadJobs.clear()
    if (jobs.isEmpty()) return block() // Never started: nothing to wait for.
    // Not a child of appScope, which may be cancelled by now.
    CoroutineScope(dispatchers.ui).launch {
      for (job in jobs) job.cancelAndJoin()
      // A load can end before the UI dispatcher has run the last thing it queued here, the install
      // of its code, which needs the Zipline dispatcher. Queue behind that.
      yield()
      block()
    }
  }

  /**
   * The jobs of the code updates scopes that may still be loading. Confined to the UI dispatcher.
   * Not one parent job: that would keep appScope waiting for an app that is stopped, not closed.
   */
  private val loadJobs = mutableListOf<Job>()

  private fun newCodeUpdatesScope(): CoroutineScope {
    val job = SupervisorJob(appScope.coroutineContext.job)
    loadJobs.removeAll { it.isCompleted }
    loadJobs += job
    return CoroutineScope(job)
  }

  private fun CoroutineScope.collectCodeUpdates(eventListenerFactory: EventListener.Factory) {
    val loadScope = this
    launch(dispatchers.zipline) {
      codeUpdatesFlow(eventListenerFactory).collect {
        codeSessionLoaded(it, loadScope)
      }
    }
  }

  /** [loadScope]: the code updates scope that loaded [next]. */
  private fun codeSessionLoaded(next: CodeSession<A>, loadScope: CoroutineScope) {
    dispatchers.checkZipline()

    next.scope.launch(dispatchers.ui) {
      val previous = state

      // Its load is not the current one: we're stopped, or were stopped and started again since. Discard
      // the newly-loaded code, and leave alone what the current load runs.
      if (previous.codeUpdatesScope !== loadScope) {
        next.stop()
        return@launch
      }

      // Clean up the previous session.
      previous.codeSession?.let { codeSessionListener.forget(it) }
      previous.codeSession?.stop()

      // Boot up the new code.
      state = State.Running(loadScope, next)
      mutableZipline.value = (next as? ZiplineCodeSession)?.zipline
      next.addListener(codeSessionListener)
      next.start()

      for (listener in listeners) {
        listener.codeSessionChanged(next)
      }
    }
  }

  private sealed class State<A : AppService> {
    /** Non-null if we're prepared for code updates and restarts. */
    open val codeUpdatesScope: CoroutineScope?
      get() = null

    /** Non-null if we're running code. */
    open val codeSession: CodeSession<A>?
      get() = null

    class Idle<A : AppService> : State<A>()

    class Running<A : AppService>(
      override val codeUpdatesScope: CoroutineScope,
      override val codeSession: CodeSession<A>,
    ) : State<A>()

    class Starting<A : AppService>(
      override val codeUpdatesScope: CoroutineScope,
    ) : State<A>()

    class Crashed<A : AppService>(
      override val codeUpdatesScope: CoroutineScope,
      val exception: Throwable?,
    ) : State<A>()
  }

  interface Listener<A : AppService> {
    fun codeSessionChanged(next: CodeSession<A>)
  }
}
