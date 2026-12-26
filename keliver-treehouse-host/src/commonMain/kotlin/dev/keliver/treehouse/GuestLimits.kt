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
@file:OptIn(EngineApi::class, InternalCoroutinesApi::class)

package dev.keliver.treehouse

import app.cash.zipline.EngineApi
import app.cash.zipline.InterruptHandler
import app.cash.zipline.QuickJs
import app.cash.zipline.QuickJsException
import kotlin.concurrent.Volatile
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Delay
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.Runnable

internal const val DEFAULT_GUEST_TURN_LIMIT_MILLIS: Long = 10_000
internal const val DEFAULT_GUEST_MEMORY_LIMIT_BYTES: Long = 256L * 1024 * 1024

// Remove once the fork can close such an engine safely (1.28.0-keliver.3).
/**
 * True where Zipline calls the engine from Kotlin/Native. With no memory left, the engine cannot give Zipline the text of an error or of
 * a call, and there Zipline then throws a [NullPointerException]. If that happens in a guest's call to the host, it leaves the engine's own
 * frames without cleaning up, and closing such an engine ends the process. Java's exceptions wait until the engine's frames have returned.
 */
internal expect val exceptionsSkipTheEnginesFrames: Boolean

/** What a guest may use before it is ended. 0 is no limit. */
internal class GuestLimits(
  val turnMillis: Long = DEFAULT_GUEST_TURN_LIMIT_MILLIS,
  val memoryBytes: Long = DEFAULT_GUEST_MEMORY_LIMIT_BYTES,
) {
  init {
    require(turnMillis >= 0) { "guestTurnLimitMillis is $turnMillis: give the milliseconds one task may take, or 0 for no limit" }
    require(memoryBytes >= 0) { "guestMemoryLimitBytes is $memoryBytes: give the bytes the guest may use, or 0 for no limit" }
  }
}

/** The guest went over one of its limits and was ended. [cause] is what the engine threw, if that was not caught on the way. */
internal class GuestLimitException(message: String, cause: Throwable?) : Exception(message, cause)

/**
 * The turns of one app's Zipline thread: a turn is one task on its dispatcher. The thread does nothing else while guest code runs, so a
 * guest that does not return is a turn that does not end. Confined to that thread.
 */
internal class GuestTurns {
  /** Changes with each turn. */
  var turn = 0L
    private set

  /** The guards whose guest went over the limit in this turn. */
  private val overrun = mutableListOf<GuestGuard>()

  fun overran(guard: GuestGuard) {
    overrun += guard
  }

  fun run(block: Runnable) {
    turn++
    try {
      block.run()
    } finally {
      if (overrun.isNotEmpty()) {
        val guards = overrun.toList()
        overrun.clear()
        for (guard in guards) guard.turnEnded()
      }
    }
  }
}

/** Counts each task of [delegate] as a turn, and is otherwise that dispatcher. */
internal fun CoroutineDispatcher.countingTurns(turns: GuestTurns, scopeFailures: ScopeFailures? = null): CoroutineDispatcher {
  val delay = this as? Delay ?: return TurnDispatcher(this, turns, scopeFailures)
  return DelayTurnDispatcher(this, delay, turns, scopeFailures)
}

private open class TurnDispatcher(
  private val delegate: CoroutineDispatcher,
  private val turns: GuestTurns,
  private val scopeFailures: ScopeFailures?,
) : CoroutineDispatcher() {
  override fun isDispatchNeeded(context: CoroutineContext) = delegate.isDispatchNeeded(context)

  override fun dispatch(context: CoroutineContext, block: Runnable) = delegate.dispatch(context, Runnable { turns.run(block) })

  /**
   * Zipline makes the scope of a guest's timers and of the host's answers to it with `CoroutineScope(dispatcher)`, which is
   * `dispatcher + Job()`, and takes no handler for what fails there: it would be the process's uncaught exception. The dispatcher given to
   * the loader adds the handler here. (`withContext(dispatcher)` adds the dispatcher to another context, and does not come here.)
   */
  override fun plus(context: CoroutineContext): CoroutineContext {
    val sum = super.plus(context)
    return if (scopeFailures == null) sum else sum + scopeFailures.newHandler(sum[Job])
  }

  /** The loader's dispatcher is the app's: code on one need not be dispatched to be on the other. */
  override fun equals(other: Any?) = other is TurnDispatcher && other.delegate == delegate

  override fun hashCode() = delegate.hashCode()

  override fun toString() = delegate.toString()
}

/** For a delegate with its own time, as a test's. What it resumes is dispatched here, so it is a turn. */
private class DelayTurnDispatcher(
  delegate: CoroutineDispatcher,
  private val delay: Delay,
  turns: GuestTurns,
  scopeFailures: ScopeFailures?,
) : TurnDispatcher(delegate, turns, scopeFailures),
  Delay {
  override fun scheduleResumeAfterDelay(timeMillis: Long, continuation: CancellableContinuation<Unit>) =
    delay.scheduleResumeAfterDelay(timeMillis, continuation)

  override fun invokeOnTimeout(timeMillis: Long, block: Runnable, context: CoroutineContext): DisposableHandle =
    delay.invokeOnTimeout(timeMillis, block, context)
}

/**
 * Brings what fails in a Zipline's own scope to that Zipline's [GuestGuard]. `Zipline.create()` makes the scope and then calls
 * `ziplineCreated()`, without a pause: the newest handler is the one of the Zipline that was just created.
 */
internal class ScopeFailures {
  private var newest: Handler? = null

  fun newHandler(scope: Job?): CoroutineExceptionHandler = Handler(scope).also { newest = it }

  fun ziplineCreated(guard: GuestGuard) {
    newest?.guard = guard
    guard.scope = newest?.scope
    newest = null
  }

  private class Handler(val scope: Job?) :
    AbstractCoroutineContextElement(CoroutineExceptionHandler),
    CoroutineExceptionHandler {
    var guard: GuestGuard? = null

    override fun handleException(context: CoroutineContext, exception: Throwable) {
      val guard = guard ?: throw exception
      guard.scopeFailed(exception)
    }
  }
}

// Remove once the fork can close such an engine safely (1.28.0-keliver.3).
/**
 * Whether an engine had to be left as it is (see [GuestGuard.engineIsLost]). Each one keeps up to the whole memory limit until the process
 * ends, so once there is one, this process loads no more guests. Written and read on the threads of all apps.
 */
internal class AbandonedEngines {
  @Volatile
  var any = false

  companion object {
    /** The one of this process. Tests, which run many apps in one process, have their own. */
    val process = AbandonedEngines()

    const val REFUSAL = "the screen's code was not loaded: an earlier screen's code failed as when it needs more memory than its limit, and " +
      "left an engine that cannot be closed; no more code is loaded until the app's next start"
  }
}

/** Holds one Zipline to [limits], and says what its failures are. Confined to the Zipline thread. */
internal class GuestGuard(
  private val limits: GuestLimits,
  private val turns: GuestTurns,
  private val timeSource: TimeSource = TimeSource.Monotonic,
  private val exceptionsSkipFrames: Boolean = exceptionsSkipTheEnginesFrames,
  private val abandoned: AbandonedEngines = AbandonedEngines.process,
) : InterruptHandler {
  /** The Zipline's own scope. Zipline calls the guest only while it is active. */
  var scope: Job? = null

  // Remove once the fork can close such an engine safely (1.28.0-keliver.3).
  /**
   * The engine may neither run nor be closed any more (see [exceptionsSkipTheEnginesFrames]). It is left as it is, with its memory, until
   * the process ends. Zipline's exception does not say whether it was thrown in a call to the host, so each one counts.
   */
  var engineIsLost = false
    private set

  // Remove once the fork can close such an engine safely (1.28.0-keliver.3).
  /**
   * While the code loads: whether the guest's code is what runs. The loader and the app's own `bindServices` can throw the same exception,
   * and say nothing about the engine.
   */
  var guestCodeLoads = false

  private val turnLimit: Duration = limits.turnMillis.milliseconds

  /** The turn [busy] counts, and when it was last added to. */
  private var turn = -1L
  private var lastPoll: TimeMark = timeSource.markNow()
  private var busy = Duration.ZERO

  /** Once true, the guest never runs again: each call into it ends at once. */
  private var overran = false

  /** The Zipline cannot go on, so whatever fails after the first failure is a consequence of it. */
  private var ended = false
  private var told = false

  /** What failed while there was nobody to tell. */
  private var early: Throwable? = null
  private var tell: ((Throwable) -> Unit)? = null

  fun limit(quickJs: QuickJs) {
    quickJs.gcThreshold = FIRST_GC_BYTES
    if (limits.memoryBytes > 0) {
      quickJs.memoryLimit = limits.memoryBytes
      // Else cycles that a collection would free could reach the limit first.
      quickJs.gcThreshold = minOf(FIRST_GC_BYTES, limits.memoryBytes / 2)
    }
    if (limits.turnMillis > 0) quickJs.interruptHandler = this
  }

  // Remove once the fork can close such an engine safely (1.28.0-keliver.3).
  fun refuseIfAnEngineIsLeft() {
    if (abandoned.any) throw GuestLimitException(AbandonedEngines.REFUSAL, cause = null)
  }

  /** The engine asks this every some 10 000 steps. True ends the guest's code, which cannot catch it. */
  override fun poll(): Boolean {
    if (overran) return true
    if (turn != turns.turn) {
      turn = turns.turn
      busy = Duration.ZERO
      lastPoll = timeSource.markNow()
      return false
    }
    // The engine counts steps, not time. Light steps (a plain loop) take well under a millisecond between two polls; heavy ones (sorting,
    // parsing, long texts) can take seconds. So can one call into the host, and a pause of the process, which this cannot tell from heavy
    // steps. Alone, none of them is a guest that does not answer; ten in one turn are. A loop of heavy steps is therefore ended later than
    // the limit says: with 5 s between two polls and a limit of 10 s, after some 50 s.
    busy += minOf(lastPoll.elapsedNow(), turnLimit / 10)
    lastPoll = timeSource.markNow()
    if (busy < turnLimit) return false
    overran = true
    ended = true
    turns.overran(this)
    return true
  }

  /** The turn in which the guest went over is over: normally its failure has been told. If something caught it, it is told here. */
  fun turnEnded() {
    if (!told) report(overrunOf(cause = null))
  }

  /** A timer, or the delivery of a host's answer, failed. That cancels the scope of the Zipline, which cannot go on without it. */
  fun scopeFailed(exception: Throwable) {
    checkEngine(exception)
    ended = true
    report(exception)
  }

  private fun report(exception: Throwable) {
    val tell = tell
    if (tell != null) {
      tell(exception)
    } else if (early == null) {
      early = exception
    }
  }

  /** From now on [tell] is told what fails outside of a call. Throws what failed before. */
  fun start(tell: (Throwable) -> Unit) {
    this.tell = tell
    val early = early ?: return
    this.early = null
    throw early
  }

  /** What to tell the app about [exception]: a limit by its name, and nothing for what only follows from a failure it was told. */
  fun failureToTell(exception: Throwable): Throwable? {
    checkEngine(exception)
    return namedFailure(exception)
  }

  /** [failureToTell] for a load that failed. */
  fun loadFailureToTell(exception: Throwable): Throwable? {
    if (guestCodeLoads) checkEngine(exception)
    return namedFailure(exception)
  }

  private fun namedFailure(exception: Throwable): Throwable? {
    // After an overrun [exception] is the better cause: the crash rollback looks for the engine's exception in it.
    val first = if (overran) exception else early ?: exception
    early = null
    val failure = asLimit(first)
    // A limit, or an engine that had no message for the first failure and will have none for the next.
    if (failure is GuestLimitException || failure !== first) ended = true
    if (told && ended) return null
    told = true
    return failure
  }

  // Remove once the fork can close such an engine safely (1.28.0-keliver.3).
  /** A call into the guest failed and its caller goes on without it. That is told only if the engine is lost by it: the guest is then over. */
  fun failureCaught(exception: Throwable) {
    if (engineIsLost) return
    checkEngine(exception)
    if (engineIsLost) report(exception)
  }

  // Remove once the fork can close such an engine safely (1.28.0-keliver.3).
  private fun checkEngine(exception: Throwable) {
    if (engineIsLost || limits.memoryBytes == 0L || !exception.anyCause { it.isLostText() }) return
    engineIsLost = true
    abandoned.any = true
    ended = true
    scope?.cancel()
  }

  // Remove once the fork can close such an engine safely (1.28.0-keliver.3).
  private fun Throwable.isLostText() = exceptionsSkipFrames && this is NullPointerException && message == null

  private fun overrunOf(cause: Throwable?) =
    GuestLimitException("the screen's code did not answer for ${limits.turnMillis.inSeconds()}, and was ended", cause)

  private fun asLimit(exception: Throwable): Throwable {
    if (exception is GuestLimitException) return exception
    if (overran) return overrunOf(cause = exception)
    val limit = "its limit of ${limits.memoryBytes.inMebibytes()}"
    return when {
      limits.memoryBytes > 0 && exception.anyCause { it.isOutOfMemory() } ->
        GuestLimitException("the screen's code needed more memory than $limit", exception)

      // Remove once the fork can close such an engine safely (1.28.0-keliver.3).
      engineIsLost ->
        GuestLimitException("the screen's code failed and the engine had no message for it, as when it needs more memory than $limit", exception)

      // Often this is the memory too: with none left, the engine cannot make its error's message. But a guest's `throw Error()` has none either.
      exception.anyCause { it is QuickJsException && it.message.isNullOrBlank() } ->
        IllegalStateException("the screen's code failed, and the engine gave no message for it", exception)

      else -> exception
    }
  }

  /** The second is the engine's error as a guest's exception that crossed the bridge names it. */
  private fun Throwable.isOutOfMemory(): Boolean {
    val message = message.orEmpty()
    return (this is QuickJsException && "out of memory" in message) || "InternalError: out of memory" in message
  }
}

private inline fun Throwable.anyCause(predicate: (Throwable) -> Boolean): Boolean {
  var next: Throwable? = this
  var depth = 0
  while (next != null && depth++ < 16) {
    if (predicate(next)) return true
    next = next.cause
  }
  return false
}

private fun Long.inSeconds() = if (this % 1000 == 0L) "${this / 1000} s" else "$this ms"

private fun Long.inMebibytes() = if (this % (1024 * 1024) == 0L) "${this / (1024 * 1024)} MiB" else "$this bytes"
