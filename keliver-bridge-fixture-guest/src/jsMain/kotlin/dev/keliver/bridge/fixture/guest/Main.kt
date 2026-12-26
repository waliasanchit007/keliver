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
package dev.keliver.bridge.fixture.guest

import app.cash.zipline.Zipline
import app.cash.zipline.ZiplineException
import dev.keliver.bridge.BridgeCallFailed
import dev.keliver.bridge.fixture.AddressRequest
import dev.keliver.bridge.fixture.Purpose
import dev.keliver.bridge.fixture.RoundTripDriver
import dev.keliver.bridge.fixture.ShopActions
import dev.keliver.bridge.fixture.ShopActionsBridge
import dev.keliver.bridge.fixture.ShopActionsService
import dev.keliver.bridge.fixture.Waits
import dev.keliver.bridge.fixture.WaitsBridge
import dev.keliver.capabilities.HostHttpFailed
import dev.keliver.capabilities.withRequestProgress
import dev.keliver.capabilities.withRequestTimeout
import dev.keliver.http.HOST_HTTP_SERVICE
import dev.keliver.http.HostHttpProvider
import dev.keliver.http.HttpRequest
import dev.keliver.http.KeliverHttp
import dev.keliver.treehouse.ZiplineTreehouseUi
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield

/** Runs when the host loads this guest: takes the host's bridges, binds the test's driver. */
fun main() {
  val zipline = Zipline.get()
  val raw = zipline.take<ShopActionsService>(ShopActionsBridge.NAME)
  zipline.bind<RoundTripDriver>(RoundTripDriver.NAME, GuestDriver(ShopActionsBridge.take(zipline), WaitsBridge.take(zipline), raw))
  zipline.bind<ZiplineTreehouseUi>("backGestureUi", BackGestureUi())
  bindLimitsApps(zipline)
  zipline.bind<RoundTripDriver>("HttpDriver", HttpDriver(KeliverHttp(zipline.take<HostHttpProvider>(HOST_HTTP_SERVICE))))
}

/** Sends one POST to the host's HostHttp and answers with how it ended and what its progress listener heard. */
private class HttpDriver(private val http: KeliverHttp) : RoundTripDriver {
  override suspend fun run(step: String): String {
    // Once this call has suspended, Zipline keeps one more service for its cancellation: the same number for every step.
    yield()
    val heard = mutableListOf<String>()
    val first = CompletableDeferred<Unit>()
    suspend fun send() = withRequestProgress(
      onUpload = { sent, total ->
        heard += "$sent/$total"
        first.complete(Unit)
      },
    ) { http.requestRaw(HttpRequest("POST", "/$step", body = "0123456789")).body }
    val end = try {
      when (step) {
        "plain" -> http.requestRaw(HttpRequest("POST", "/plain", body = "0123456789")).body
        "timeout" -> withRequestTimeout(300.milliseconds) { send() }
        "cancel" -> coroutineScope {
          val call = launch { send() }
          first.await()
          call.cancelAndJoin()
          "cancelled"
        }
        else -> send()
      }
    } catch (e: HostHttpFailed) {
      "${e.kind}"
    }
    return "$end $heard"
  }
}

private class GuestDriver(
  private val shop: ShopActions,
  private val waits: Waits,
  /** The service itself, without take's wrapper: what Zipline hands a guest, whole. */
  private val raw: ShopActionsService,
) : RoundTripDriver {
  override suspend fun run(step: String): String = try {
    when (step) {
      "openRoute" -> "ok ${shop.openRoute("/cart")}"
      "share" -> shop.share("hello", null).let { "ok" }
      "pickAddress" -> shop.pickAddress(AddressRequest(Purpose.BILLING, "1 Main")).let { "ok ${it.line} ${it.tags}" }
      "findCoupon" -> "ok ${shop.findCoupon("NONE")}"
      "findCouponFound" -> "ok ${shop.findCoupon("WELCOME")}"
      "track" -> shop.track("viewed", mapOf("item" to "beans")).let { "ok" }
      "waitBriefly" -> "ok ${waits.waitBriefly()}"
      // The guest stops waiting before the host answers: the host's side is cancelled.
      "cancelPick" -> "ok ${withTimeoutOrNull(300) { shop.pickAddress(AddressRequest(Purpose.DELIVERY, null)) }}"
      // Everything a host's failure sends the guest: Zipline's whole exception text.
      "rawOpenRoute" -> try {
        "ok ${raw.openRoute("/cart")}"
      } catch (e: ZiplineException) {
        "raw ${e.message}"
      }
      // NF2: build-support links every guest with Kotlin's Long as a JavaScript BigInt
      // (-Xes-long-as-bigint), which only the fork's engine (QuickJS 2026) runs. From the step's
      // length, so the compiler cannot fold it; past 2^53, where a JavaScript number loses digits.
      "longKind" -> (step.length.toLong() * 1_000_000_000_000_000_000L + 7L).let { "ok ${jsTypeOf(it)} $it ${it % 1_000L}" }
      else -> "unknown step $step"
    }
  } catch (e: BridgeCallFailed) {
    "failed ${e.message}"
  }
}
