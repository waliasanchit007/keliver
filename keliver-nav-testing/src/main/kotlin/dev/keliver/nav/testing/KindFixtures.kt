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
package dev.keliver.nav.testing

import androidx.compose.runtime.Composable
import dev.keliver.nav.KeliverNavController
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation

/** How the app's fake capabilities (HTTP, bridges, storage, analytics) answer a call, for one run of a kind. */
public enum class KindCapabilityMode {
  /** Every call is recorded and then fails. */
  FailOnAnyCall,

  /** A suspending call is recorded and never completes; a plain call (a storage read) is answered. */
  NeverAnswer,

  /** A [KindChannel.Storage] call is answered (suspending or not); a suspending call of any other channel never completes. */
  AnswerStorageOnly,

  /** Every call is recorded and answered at once, with the fixture. */
  AnswerAtOnce,

  /**
   * A suspending call is recorded and held; it is answered only when [KindCallLog.releaseHeld] is called (a request that comes back
   * LATE: after the visit that made it was left, and the kind was bound to another item). A plain call is answered at once.
   */
  HoldUntilReleased,
}

/**
 * What a call is, for decision 7: a [Network] call is what a `Fetch` kind makes (whatever carries it: HTTP, a bridge to the
 * platform's own client); a [Storage] call is what a `Cache` kind makes; [Other] is everything else (analytics, a bridge that does
 * neither). A `Cache` kind that makes any call that is not [Storage] fails; an `Arguments` kind that makes any call fails.
 */
public enum class KindChannel { Network, Storage, Other }

/**
 * One call a kind made to a capability: its [channel], the app's own word for what it went through ([label]: `"http"`,
 * `"bridge"`, `"analytics"`; the channel's name by default) and [what] it asked.
 *
 * [oncePerVisit] is the TEST FIXTURE's marker, never app code: a fake that stands for something that must happen once in a visit
 * (a "screen viewed", a read marked seen) sets it on the calls it records, and `assertInertAfterVisit` then fails an equal call made
 * twice in one visit. A call without it may repeat (a poll, an event logged for two rows, a call made again on recomposition).
 */
public data class KindCall(
  val channel: KindChannel,
  val what: String,
  val label: String = channel.name.lowercase(),
  val oncePerVisit: Boolean = false,
) {
  override fun toString(): String = "$label \"$what\""
}

/** What a capability that was told to fail throws. */
public class KindCapabilityCalled(public val call: KindCall) : RuntimeException("capability called: $call")

/**
 * The record of what a kind did to its capabilities, and the way they answer. The app's fakes route every call through
 * [call] or [callNow]:
 *
 * ```
 * class FakeHttp(private val log: KindCallLog, private val bodies: Map<String, String>) : Http {
 *   override suspend fun get(path: String): String = log.call(KindChannel.Network, "GET $path", label = "http") { bodies.getValue(path) }
 * }
 * ```
 *
 * A call made from another thread than the test's is recorded, and fails the assertion that saw it: the fakes must answer on the
 * dispatcher they are called on (virtual time does not reach `Dispatchers.IO`).
 */
public class KindCallLog(public var mode: KindCapabilityMode = KindCapabilityMode.AnswerAtOnce) {
  private val owner: Thread = Thread.currentThread()
  private val recorded = mutableListOf<KindCall>()
  private val offThread = mutableListOf<String>()
  private val held = mutableListOf<CompletableDeferred<Unit>>()

  /** Every call so far, in order. */
  public val calls: List<KindCall> get() = synchronized(recorded) { recorded.toList() }

  /** The calls made from a thread that is not the test's, as `call (thread name)`. */
  internal val callsOffTheTestThread: List<String> get() = synchronized(recorded) { offThread.toList() }

  private fun record(call: KindCall) {
    synchronized(recorded) {
      recorded += call
      if (Thread.currentThread() !== owner) offThread += "$call (on thread '${Thread.currentThread().name}')"
    }
  }

  /** A suspending call: recorded, then failed, never answered or answered by [answer], as [mode] says. */
  public suspend fun <T> call(channel: KindChannel, what: String, label: String = channel.name.lowercase(), oncePerVisit: Boolean = false, answer: () -> T): T {
    val call = KindCall(channel, what, label, oncePerVisit)
    record(call)
    return when (mode) {
      KindCapabilityMode.FailOnAnyCall -> throw KindCapabilityCalled(call)
      KindCapabilityMode.NeverAnswer -> awaitCancellation()
      KindCapabilityMode.AnswerStorageOnly -> if (channel == KindChannel.Storage) answer() else awaitCancellation()
      KindCapabilityMode.AnswerAtOnce -> answer()
      KindCapabilityMode.HoldUntilReleased -> {
        val gate = CompletableDeferred<Unit>()
        synchronized(recorded) { held += gate }
        gate.await()
        answer()
      }
    }
  }

  /**
   * How many held suspending calls ([KindCapabilityMode.HoldUntilReleased]) have a caller still waiting. Cancelling a caller does not
   * cancel its gate, so a call whose caller was cancelled is counted as well: harmless, since releasing it answers nobody.
   */
  internal val heldCount: Int get() = synchronized(recorded) { held.count { it.isActive } }

  /** Answers every held call now: the late answers. A call whose coroutine was cancelled meanwhile is not answered (as it would not be). */
  internal fun releaseHeld() {
    val gates = synchronized(recorded) { held.toList().also { held.clear() } }
    gates.forEach { it.complete(Unit) }
  }

  /** A plain call (a storage read, an analytics event): recorded; fails in [KindCapabilityMode.FailOnAnyCall], else [answer]. */
  public fun <T> callNow(channel: KindChannel, what: String, label: String = channel.name.lowercase(), oncePerVisit: Boolean = false, answer: () -> T): T {
    val call = KindCall(channel, what, label, oncePerVisit)
    record(call)
    if (mode == KindCapabilityMode.FailOnAnyCall) throw KindCapabilityCalled(call)
    return answer()
  }
}

/**
 * What the app's fakes are built on for one run: the [log] of calls, [appScope], a stand-in for the application's own
 * coroutine scope (an app that launches work into one gives its fakes this one; its jobs run on the test's virtual time), and
 * the [nav] controller of the run (for an app whose screens open routes through one it holds). A kind must leave nothing
 * running in the scope after a visit (`assertInertAfterVisit`).
 */
public class KindEnvironment<R : Any>(public val log: KindCallLog, public val appScope: CoroutineScope, public val nav: KeliverNavController<R>)

/**
 * What an app gives the generated tests of one kind (the scaffolder writes the class with these to fill in), for ONE `Fetch` kind:
 *
 * ```
 * KindFixtures(
 *   home = Route.Home,
 *   provide = { env, content ->
 *     CompositionLocalProvider(LocalHttp provides FakeHttp(env.log), LocalAppScope provides env.appScope) { content() }
 *   },
 *   routeStrings = { listOf("Profile #${it.id}") },   // what the route puts on screen, loaded or not
 *   dataStrings = { listOfNotNull(Names[it.id]) },    // what the FETCHED data puts on screen
 * )
 * ```
 *
 * @param home a route of the app that is not the kind's: where the stack starts, so the kind is opened from it.
 * @param provide wraps the content in the app's capabilities, its fakes built on the [KindEnvironment]'s [KindCallLog] (usually a
 *   `CompositionLocalProvider` of the app's HTTP, bridge, storage and analytics fakes, and of its application scope).
 * @param routeStrings the strings the ROUTE's arguments put on screen whether or not anything was loaded (a title made of the
 *   route's name, an id): they may be drawn while the data is awaited, so they are NOT checked as "data not yet arrived"; a
 *   revealable kind's shell (no route yet) must still not hold them, and an `Arguments` kind must draw them.
 * @param dataStrings the strings the FETCHED (or cached) data of [A] puts on screen, and only those: what the shell must not
 *   hold and what must not be drawn before the data arrives. Never a string the route supplies.
 */
public class KindFixtures<R : Any, A : R>(
  public val home: R,
  public val provide: @Composable (env: KindEnvironment<R>, content: @Composable () -> Unit) -> Unit = { _, content -> content() },
  public val routeStrings: (A) -> List<String> = { emptyList() },
  public val dataStrings: (A) -> List<String> = { emptyList() },
)
