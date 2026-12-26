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
import app.cash.zipline.ZiplineApiMismatchException
import app.cash.zipline.ZiplineScope
import app.cash.zipline.withScope
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.leaks.LeakDetector
import dev.keliver.protocol.RedwoodVersion
import dev.keliver.protocol.host.HostProtocol
import kotlin.concurrent.Volatile
import kotlinx.coroutines.CoroutineScope

@OptIn(ExperimentalKeliverHostFeaturesApi::class)
internal class ZiplineCodeSession<A : AppService>(
  dispatchers: TreehouseDispatchers,
  eventPublisher: EventPublisher,
  appScope: CoroutineScope,
  appService: A,
  private val frameClockFactory: FrameClock.Factory,
  val zipline: Zipline,
  private val leakDetector: LeakDetector,
  override val hostProtocol: HostProtocol,
  private val hostFeatures: Set<String> = emptySet(),
  private val hostSignals: HostSignals? = null,
) : CodeSession<A>(
  dispatchers = dispatchers,
  eventPublisher = eventPublisher,
  appScope = appScope,
  appService = appService,
) {
  private val ziplineScope = ZiplineScope()

  @Volatile
  private var _guestProtocolVersion: RedwoodVersion? = null

  override val guestProtocolVersion: RedwoodVersion get() =
    checkNotNull(_guestProtocolVersion) {
      "Cannot access guest version before ziplineStart"
    }

  override fun ziplineStart() {
    eventPublisher.onSessionStart(::handleUncaughtException)

    val appLifecycle = appService.withScope(ziplineScope).appLifecycle

    _guestProtocolVersion = try {
      appLifecycle.guestProtocolVersion
    } catch (_: ZiplineApiMismatchException) {
      RedwoodVersion.Unknown
    }

    val host = RealAppLifecycleHost(
      appLifecycle = appLifecycle,
      frameClock = frameClockFactory.create(scope, dispatchers),
      eventPublisher = eventPublisher,
      codeSession = this,
      features = hostFeatures,
      hostSignals = hostSignals,
    )

    appLifecycle.start(host)
  }

  override fun ziplineStop() {
    // This calls the guest, which may not answer any more. Its engine is closed all the same.
    try {
      ziplineScope.close()
    } catch (e: Throwable) {
      tellFailure(e)
    }
    try {
      zipline.closeUnlessLost()
    } finally {
      // Remove once the fork can close such an engine safely (1.28.0-keliver.3).
      // An engine that could not be closed keeps its Zipline, which is no leak of the app's.
      if (!eventPublisher.engineIsLost) leakDetector.watchReference(zipline, "code session stopped")
    }
  }

  override fun newServiceScope(): ServiceScope<A> {
    val ziplineScope = ZiplineScope()

    return object : ServiceScope<A> {
      override fun apply(appService: A): A {
        return appService.withScope(ziplineScope)
      }

      override fun close() {
        ziplineScope.close()
      }
    }
  }
}
