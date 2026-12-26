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
@file:OptIn(DelicateCoroutinesApi::class, ExperimentalCoroutinesApi::class)

package dev.keliver.treehouse

import app.cash.zipline.Zipline
import app.cash.zipline.ZiplineManifest
import app.cash.zipline.loader.LoaderEventListener
import app.cash.zipline.loader.ManifestVerifier
import app.cash.zipline.loader.ZiplineCache
import app.cash.zipline.loader.ZiplineHttpClient
import dev.keliver.bridge.fixture.RoundTripDriver
import dev.keliver.compose.root.protocol.host.KeliverComposeHostProtocol
import dev.keliver.leaks.LeakDetector
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.newSingleThreadContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okio.ByteString
import okio.FileSystem

/**
 * A guest that does not answer, or that uses up its memory, costs its own app and nothing else: whole [TreehouseApp]s with a compiled
 * guest (keliver-bridge-fixture-guest's LimitsApps.kt) in a real engine, on the threads a host has.
 */
class GuestLimitsAppTest {
  @Test
  fun aGuestThatStopsAnsweringAfterItsFirstFrameIsEndedOnceAndRetryRunsIt() = runApp("loopsAfterItsFirstFrame", turnLimitMillis = 1_000) {
    assertEquals("frame", next())
    assertEndedOnce("the screen's code did not answer for 1 s")
    // The failure screen's Retry.
    retry()
    assertEquals("loaded", next())
    assertEquals("frame", next())
    assertEndedOnce("the screen's code did not answer for 1 s")
  }

  @Test
  fun aTimerThatStopsAnsweringIsEndedOnce() = runApp("loopsInATimer", turnLimitMillis = 1_000) {
    assertEndedOnce("the screen's code did not answer for 1 s")
  }

  @Test
  fun aTimerThatFailsCostsTheAppAndNotTheProcess() = runApp("failsInATimer") {
    assertEndedOnce("the timer failed")
  }

  @Test
  fun aSlowFirstFrameOfFiveSecondsIsNotEnded() = runApp("fiveSecondFirstFrame", turnLimitMillis = null) {
    repeat(3) { assertEquals("frame", next()) }
  }

  @Test
  fun aGuestThatKeepsGrowingIsEndedOnceAndRetryRunsIt() = runApp("growsAfterItsFirstFrame") {
    assertEquals("frame", next())
    assertEndedOnce("256 MiB")
    retry()
    assertEquals("loaded", next())
    assertEquals("frame", next())
  }

  @Test
  fun aTimerThatKeepsGrowingIsEndedOnce() = runApp("growsInATimer") {
    assertEndedOnce("256 MiB")
  }

  @Test
  fun anAnswerThatNeedsMoreMemoryThanTheLimitCostsTheApp() = runApp("parsesALargeAnswer") {
    assertEndedOnce("256 MiB")
  }

  @Test
  fun answersThatFillTheMemoryCostTheApp() = runApp("keepsLargeAnswers") {
    assertEndedOnce("256 MiB")
  }

  @Test
  fun aCallToTheHostWithNoMemoryLeftDoesNotEndTheProcess() = runApp("callsTheHostWithNoMemoryLeft") {
    // The JVM's engine tells the guest, which goes on. On iOS the call is the end of the guest, and only of the guest.
    if (exceptionsSkipTheEnginesFrames) {
      assertEndedOnce("256 MiB")
      retry()
      assertEquals("loaded", next())
      assertEquals("frame", next())
    } else {
      withTimeoutOrNull(15_000) { Answers.survived.receive() } ?: error("the guest did not go on")
    }
  }

  /** What the app told its host, in order. */
  private class RunningApp(private val told: Channel<String>, private val onUi: suspend (() -> Unit) -> Unit, private val app: TreehouseApp<*>) {
    suspend fun next(): String = withTimeoutOrNull(15_000) { told.receive() } ?: error("nothing more was told")

    /**
     * The wait has one limit for all of it: a guest that is not ended may go on sending frames. A debug build on the simulator takes over a
     * second for each of the 24 answers that fill the memory.
     */
    private suspend fun nextButFrames(): String = withTimeoutOrNull(120_000) {
      var next = told.receive()
      while (next == "frame") next = told.receive()
      next
    } ?: error("the guest was not ended")

    /** One failure that says [reason], then the end of the code; whatever the guest did in between, and nothing after it. */
    suspend fun assertEndedOnce(reason: String) {
      val failure = nextButFrames()
      assertTrue(failure.startsWith("failed "), failure)
      assertContains(failure, reason)
      assertEquals("unloaded", nextButFrames())
      delay(200)
      assertEquals(null, told.tryReceive().getOrNull())
    }

    suspend fun retry() = onUi { app.restart() }
  }

  /** Runs the guest's app [guestApp] until it has loaded, then [block]. A null limit is the one a host has that sets none. */
  private fun runApp(guestApp: String, turnLimitMillis: Long? = null, block: suspend RunningApp.() -> Unit) = runBlocking<Unit> {
    val told = Channel<String>(Channel.UNLIMITED)
    val ui = newSingleThreadContext("ui")
    val thread = newZiplineThread()
    val appScope = CoroutineScope(SupervisorJob())
    val appClosed = CompletableDeferred<Unit>()
    val factory = RealTreehouseApp.Factory(
      platform = object : TreehousePlatform {
        override fun newCache(name: String, maxSizeInBytes: Long, loaderEventListener: LoaderEventListener): ZiplineCache =
          error("unexpected call")

        override fun newDispatchers(applicationName: String): TreehouseDispatchers =
          object : TreehouseDispatchers by FakeDispatchers(ui, thread) {
            override fun close() {
              appClosed.complete(Unit)
            }
          }
      },
      httpClient = object : ZiplineHttpClient() {
        override suspend fun download(url: String, requestHeaders: List<Pair<String, String>>): ByteString =
          FileSystem.SYSTEM.read(fixtureGuestDir() / url.substringAfterLast('/')) { readByteString() }
      },
      frameClockFactory = object : FrameClock.Factory {
        override fun create(scope: CoroutineScope, dispatchers: TreehouseDispatchers) = object : FrameClock {
          override fun requestFrame(appLifecycle: AppLifecycle) {
            scope.launch(dispatchers.zipline) {
              delay(5)
              appLifecycle.sendFrame(0L)
              told.send("frame")
            }
          }

          override fun close() {
          }
        }
      },
      manifestVerifier = ManifestVerifier.NO_SIGNATURE_CHECKS,
      embeddedFileSystem = null,
      embeddedDir = null,
      cacheName = "zipline",
      cacheMaxSizeInBytes = 0L,
      ziplineLoaderDispatcher = Dispatchers.Default,
      loaderEventListener = LoaderEventListener.None,
      concurrentDownloads = 1,
      stateStore = MemoryStateStore(),
      leakDetector = LeakDetector.none(),
      hostProtocolFactory = KeliverComposeHostProtocol.Factory,
    )
    val spec = object : TreehouseApp.Spec<AppService>() {
      override val name = "fixture-guest"
      override val manifestUrl = flowOf("https://fixture.invalid/manifest.zipline.json")
      override val loadCodeFromNetworkOnly = true
      override val guestTurnLimitMillis = turnLimitMillis ?: super.guestTurnLimitMillis

      override suspend fun bindServices(treehouseApp: TreehouseApp<AppService>, zipline: Zipline) {
        zipline.bind<RoundTripDriver>("limitsHost", retain(Answers))
      }

      override fun create(zipline: Zipline): AppService = zipline.take("limits.$guestApp")
    }
    val listener = object : EventListener() {
      override fun codeLoadSuccess(manifest: ZiplineManifest, zipline: Zipline, startValue: Any?) {
        told.trySend("loaded")
      }

      override fun codeLoadFailed(exception: Exception, startValue: Any?) {
        told.trySend("load failed $exception")
      }

      override fun uncaughtException(exception: Throwable) {
        told.trySend("failed ${exception.message}")
      }

      override fun codeUnloaded() {
        told.trySend("unloaded")
      }
    }
    val listeners = object : EventListener.Factory {
      override fun create(app: TreehouseApp<*>, manifestUrl: String?) = listener

      override fun close() {
      }
    }
    val app = factory.create(appScope, spec, listeners)
    try {
      withContext(ui) { app.start() }
      val running = RunningApp(told, onUi = { withContext(ui) { it() } }, app = app)
      assertEquals("loaded", running.next())
      running.block()
    } finally {
      withContext(ui) { app.close() }
      // The app goes on using both threads until it closes its dispatchers.
      withTimeoutOrNull(15_000) { appClosed.await() } ?: error("the app did not close")
      appScope.cancel()
      withContext(ui) {}
      withContext(thread) {}
      thread.close()
      ui.close()
    }
  }

  /** The host's side: 10 MiB of JSON, small objects only, and never before the guest's call has suspended. */
  private object Answers : RoundTripDriver {
    val survived = Channel<Unit>(Channel.UNLIMITED)
    private val objects = "[" + "{},".repeat(10 * 1024 * 1024 / 3) + "{}]"

    override suspend fun run(step: String): String {
      delay(10)
      if (step == "survived") survived.send(Unit)
      return if (step == "objects") objects else "ok"
    }
  }
}
