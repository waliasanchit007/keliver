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
@file:OptIn(DelicateCoroutinesApi::class, ExperimentalCoroutinesApi::class, EngineApi::class, RedwoodCodegenApi::class)

package dev.keliver.treehouse

import app.cash.zipline.EngineApi
import app.cash.zipline.Zipline
import app.cash.zipline.ZiplineManifest
import app.cash.zipline.loader.LoaderEventListener
import app.cash.zipline.loader.ManifestVerifier
import app.cash.zipline.loader.ZiplineCache
import app.cash.zipline.loader.ZiplineHttpClient
import dev.keliver.RedwoodCodegenApi
import dev.keliver.bridge.fixture.RoundTripDriver
import dev.keliver.compose.root.protocol.host.KeliverComposeHostProtocol
import dev.keliver.leaks.LeakDetector
import kotlin.test.Test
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
    assertEndedOnce("256 MiB", NO_MESSAGE)
    assertRetryRunsIt()
  }

  @Test
  fun aTimerThatKeepsGrowingIsEndedOnce() = runApp("growsInATimer") {
    assertEndedOnce("256 MiB", NO_MESSAGE)
  }

  @Test
  fun anAnswerThatNeedsMoreMemoryThanTheLimitCostsTheApp() = runApp("parsesALargeAnswer") {
    assertEndedOnce("256 MiB", NO_MESSAGE)
  }

  @Test
  fun answersThatFillTheMemoryCostTheApp() = runApp("keepsLargeAnswers") {
    assertEndedOnce("256 MiB", NO_MESSAGE)
  }

  @Test
  fun aCallToTheHostWithNoMemoryLeftDoesNotEndTheProcess() = runApp("callsTheHostWithNoMemoryLeft") {
    // The engine tells the guest, which goes on.
    withTimeoutOrNull(15_000) { Answers.survived.receive() } ?: error("the guest did not go on")
  }

  /**
   * Its engine has nothing left, often not even for its error's message. It is closed all the same, and the process loads code as before.
   * What fails is a call to the host, so the guest may say only that ([HOST_CALL_FAILED]), and not that it was the memory.
   */
  @Test
  fun aGuestThatFailsWithNoMemoryLeftIsEndedOnceAndNewCodeLoads() {
    runApp("failsWithNoMemoryLeft") {
      assertEquals("frame", next())
      assertEndedOnce("256 MiB", NO_MESSAGE, HOST_CALL_FAILED)
      assertRetryRunsIt()
      assertEndedOnce("256 MiB", NO_MESSAGE, HOST_CALL_FAILED)
    }
    runApp("wellBehaved") { repeat(2) { assertEquals("frame", next()) } }
  }

  /** The host cannot read it. That fails in the guest, and what the guest does not catch ends it like any other failure. */
  @Test
  fun aCallThatIsNoCallCostsTheAppAndNotTheProcess() = runApp("sendsWhatIsNoCall") {
    assertEquals("frame", next())
    assertEndedOnce(HOST_CALL_FAILED)
    assertRetryRunsIt()
  }

  @Test
  fun aGuestThatStopsAnsweringWhileItLoadsIsALoadThatFailed() = runApp("wellBehaved", turnLimitMillis = 1_000, loopsWhileItLoads = true, loads = false) {
    assertEquals("load failed the screen's code did not answer for 1 s, and was ended", nextButUnloaded())
  }

  @Test
  fun anotherAppGoesOnWhileAGuestDoesNotAnswer() = runApp("loopsAfterItsFirstFrame", turnLimitMillis = 8_000) {
    assertEquals("frame", next())
    runApp("wellBehaved") { repeat(5) { assertEquals("frame", next()) } }
    assertTrue(nothingWasTold(), "the first guest was still in its second frame")
    assertEndedOnce("the screen's code did not answer for 8 s")
  }

  @Test
  fun theHostGetsWhatTheGuestPrints() {
    val printed = Channel<String>(Channel.UNLIMITED)
    runApp("prints", onPrint = { level, message, throwable -> printed.trySend("$level: $message, ${throwable != null}") }) {
      repeat(2) { assertEquals("frame", next()) }
      // The first is from before the code has loaded.
      assertEquals(listOf("warn: loading, false", "info: one, false", "error: two, true"), List(3) { printed.tryReceive().getOrNull() })
      assertEquals(null, printed.tryReceive().getOrNull())
    }
  }

  @Test
  fun aListenerThatFailsCostsThePrintAndNotTheGuest() {
    val prints = Channel<Unit>(Channel.UNLIMITED)
    runApp(
      "prints",
      onPrint = { _, _, _ ->
        prints.trySend(Unit)
        error("the log is full")
      },
    ) {
      repeat(3) { assertEquals("frame", next()) }
      repeat(3) { assertTrue(prints.tryReceive().isSuccess) }
    }
  }

  @Test
  fun aGuestThatPrintsWithoutEndIsEndedOnce() = runApp("printsForEver", turnLimitMillis = 1_000, onPrint = { _, _, _ -> }) {
    assertEquals("frame", next())
    assertEndedOnce("the screen's code did not answer for 1 s")
  }

  /** The bundle's side of this is in keliver-gradle-plugin's PicturesFixtureTest: a module that sets this global. */
  @Test
  fun theHostReadsAFileOfTheBundleFromTheRunningGuest() = runApp("hasFiles", runFirst = "globalThis.keliverFiles = { aa: 'dGhlIGZpbGU=', bb: 7 }") {
    assertEquals("dGhlIGZpbGU=", app.bundledFile("aa"))
    assertEquals(null, app.bundledFile("bb"), "no text")
    assertEquals(null, app.bundledFile("cc"))
  }

  @Test
  fun aBundleWithNoFilesHasNone() = runApp("hasFiles") { assertEquals(null, app.bundledFile("aa")) }

  /** It does not answer for files. (A guest built before 0.5.1 does not know the question: GuestFilesTest.) */
  @Test
  fun aGuestWithALifecycleOfItsOwnHasNoFiles() = runApp("wellBehaved") { assertEquals(null, app.bundledFile("aa")) }

  /** What the app told its host, in order. */
  private class RunningApp(
    private val told: Channel<String>,
    private val onUi: suspend (() -> Unit) -> Unit,
    val app: TreehouseApp<*>,
  ) {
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

    /** Zipline closes a Zipline whose code did not load before it says so. */
    suspend fun nextButUnloaded(): String {
      val next = next()
      return if (next == "unloaded") next() else next
    }

    /** One failure that says one of [reasons], then the end of the code; whatever the guest did in between, and nothing after it. */
    suspend fun assertEndedOnce(vararg reasons: String) {
      val failure = nextButFrames()
      assertTrue(failure.startsWith("failed "), failure)
      assertTrue(reasons.any { it in failure }, failure)
      assertEquals("unloaded", nextButFrames())
      assertNothingMoreIsTold()
    }

    suspend fun assertNothingMoreIsTold() {
      delay(200)
      assertEquals(null, told.tryReceive().getOrNull())
    }

    fun nothingWasTold() = told.isEmpty

    suspend fun retry() = onUi { app.restart() }

    suspend fun assertRetryRunsIt() {
      retry()
      assertEquals("loaded", next())
      assertEquals("frame", next())
    }
  }

  /** Runs the guest's app [guestApp] until it has loaded if it [loads], then [block]. A null limit is the one a host has that sets none. */
  private fun runApp(
    guestApp: String,
    turnLimitMillis: Long? = null,
    loads: Boolean = true,
    loopsWhileItLoads: Boolean = false,
    runFirst: String? = null,
    onPrint: ((String, String, Throwable?) -> Unit)? = null,
    block: suspend RunningApp.() -> Unit,
  ) = runBlocking<Unit> {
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
      override fun ziplineCreated(zipline: Zipline) {
        if (loopsWhileItLoads) zipline.quickJs.evaluate("globalThis.loopsWhileItLoads = true")
        if (onPrint != null) zipline.quickJs.evaluate("globalThis.printsWhileItLoads = true")
        if (runFirst != null) zipline.quickJs.evaluate(runFirst)
      }

      override fun guestLog(level: String, message: String, throwable: Throwable?) {
        if (onPrint != null) onPrint(level, message, throwable) else super.guestLog(level, message, throwable)
      }

      override fun codeLoadSuccess(manifest: ZiplineManifest, zipline: Zipline, startValue: Any?) {
        told.trySend("loaded")
      }

      override fun codeLoadFailed(exception: Exception, startValue: Any?) {
        told.trySend("load failed ${exception.message}")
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
      if (loads) assertEquals("loaded", running.next())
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

  private companion object {
    /** With no memory left the engine often cannot make its error's message: then nothing says that it was the memory. */
    const val NO_MESSAGE = "the engine gave no message"

    /** What the engine throws in the guest, on every platform, when a call to the host fails in the host. */
    const val HOST_CALL_FAILED = "Java Exception"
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
