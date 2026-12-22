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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation

/** How the app's fake capabilities (HTTP, bridges, storage, analytics) answer a call, for one run of a kind. */
public enum class KindCapabilityMode {
  /** Every call is recorded and then fails. */
  FailOnAnyCall,

  /** A suspending call is recorded and never completes; a plain call (a storage read) is answered. */
  NeverAnswer,

  /** Every call is recorded and answered at once, with the fixture. */
  AnswerAtOnce,
}

/** One call a kind made to a capability: [channel] is `"http"`, `"storage"`, `"bridge"`, `"analytics"` (the app's words), [what] what it asked. */
public data class KindCall(val channel: String, val what: String) {
  override fun toString(): String = "$channel \"$what\""
}

/** What a capability that was told to fail throws. */
public class KindCapabilityCalled(public val call: KindCall) : RuntimeException("capability called: $call")

/**
 * The record of what a kind did to its capabilities, and the way they answer. The app's fakes route every call through
 * [call] or [callNow]:
 *
 * ```
 * class FakeHttp(private val log: KindCallLog, private val bodies: Map<String, String>) : Http {
 *   override suspend fun get(path: String): String = log.call("http", "GET $path") { bodies.getValue(path) }
 * }
 * ```
 */
public class KindCallLog(public var mode: KindCapabilityMode = KindCapabilityMode.AnswerAtOnce) {
  private val recorded = mutableListOf<KindCall>()

  /** Every call so far, in order. */
  public val calls: List<KindCall> get() = recorded.toList()

  /** A suspending call: recorded, then failed, never answered or answered by [answer], as [mode] says. */
  public suspend fun <T> call(channel: String, what: String, answer: () -> T): T {
    val call = KindCall(channel, what)
    recorded += call
    return when (mode) {
      KindCapabilityMode.FailOnAnyCall -> throw KindCapabilityCalled(call)
      KindCapabilityMode.NeverAnswer -> awaitCancellation()
      KindCapabilityMode.AnswerAtOnce -> answer()
    }
  }

  /** A plain call (a storage read, an analytics event): recorded; fails in [KindCapabilityMode.FailOnAnyCall], else [answer]. */
  public fun <T> callNow(channel: String, what: String, answer: () -> T): T {
    val call = KindCall(channel, what)
    recorded += call
    if (mode == KindCapabilityMode.FailOnAnyCall) throw KindCapabilityCalled(call)
    return answer()
  }
}

/**
 * What the app's fakes are built on for one run: the [log] of calls, and [appScope], a stand-in for the application's own
 * coroutine scope (an app that launches work into one gives its fakes this one; its jobs run on the test's virtual time). A
 * kind must leave nothing running in it after a visit (`assertInertAfterVisit`).
 */
public class KindEnvironment(public val log: KindCallLog, public val appScope: CoroutineScope)

/**
 * What an app gives the generated tests of one kind (the scaffolder writes the class with these to fill in).
 *
 * @param home a route of the app that is not the kind's: where the stack starts, so the kind is opened from it.
 * @param provide wraps the content in the app's capabilities, its fakes built on the [KindEnvironment]'s [KindCallLog] (usually a
 *   `CompositionLocalProvider` of the app's HTTP, bridge, storage and analytics fakes, and of its application scope).
 * @param dataStrings the strings the data of [A] puts on screen (the title the fixture answers with, the name in the route):
 *   what the shell must not hold and what must not be drawn before the data arrives.
 */
public class KindFixtures<R : Any, A : R>(
  public val home: R,
  public val provide: @Composable (env: KindEnvironment, content: @Composable () -> Unit) -> Unit = { _, content -> content() },
  public val dataStrings: (A) -> List<String> = { emptyList() },
)
