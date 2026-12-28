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
package dev.keliver.treehouse

import app.cash.zipline.Zipline
import app.cash.zipline.ZiplineManifest
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import com.example.redwood.testapp.treehouse.TestAppPresenter
import dev.keliver.treehouse.leaks.LeakWatcher
import kotlin.coroutines.CoroutineContext
import kotlin.test.Test
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest

/**
 * A code load that finishes after its app was closed (CI run 51302504796: under the start policy
 * `parallel` the cached release loaded 3 ms before the lookup named a newer one, the host closed
 * the cached app, and `createCodeSession` threw `IllegalStateException: closed`, uncaught).
 *
 * The late result is dropped quietly: its Zipline is closed, on the Zipline dispatcher while that
 * still runs, and nothing is reported as a failure of the code.
 */
class ClosedAppLateCodeTest {
  /** The UI dispatcher, holding what is dispatched to it while [holding]. */
  private class Gate(private val delegate: CoroutineDispatcher) : CoroutineDispatcher() {
    var holding = false
    private val held = ArrayDeque<Runnable>()

    override fun dispatch(context: CoroutineContext, block: Runnable) {
      if (holding) held.addLast(block) else delegate.dispatch(context, block)
    }

    /** Runs the oldest held task only; what it dispatches is held. */
    fun runOne() {
      held.removeFirst().run()
    }

    /**
     * Runs [check] and then everything held, also when [check] fails: a coroutine that stays held
     * cannot even be cancelled, so the test would hang instead of failing.
     */
    fun openAfter(check: () -> Unit) {
      try {
        check()
      } finally {
        holding = false
        while (held.isNotEmpty()) held.removeFirst().run()
      }
    }
  }

  private class Recorder : EventListener.Factory {
    val events = mutableListOf<String>()
    var zipline: Zipline? = null
    var onLoadSuccess: () -> Unit = {}

    override fun create(app: TreehouseApp<*>, manifestUrl: String?) = object : EventListener() {
      override fun codeLoadStart() = "started"

      override fun codeLoadSuccess(manifest: ZiplineManifest, zipline: Zipline, startValue: Any?) {
        this@Recorder.zipline = zipline
        events += "loaded"
        onLoadSuccess()
      }

      override fun codeLoadFailed(exception: Exception, startValue: Any?) {
        events += "failed $exception with $startValue"
      }

      override fun uncaughtException(exception: Throwable) {
        events += "uncaught $exception"
      }

      override fun codeUnloaded() {
        events += "unloaded"
      }
    }

    override fun close() {
      events += "factory closed"
    }
  }

  /** The loaded code's QuickJS instance was closed, and nothing else was reported. */
  private fun Recorder.assertDroppedQuietly() {
    assertThat(events).containsExactly("loaded", "factory closed", "unloaded")
  }

  @Test
  fun closedBetweenTheLoadAndTheSession() = runTest {
    val recorder = Recorder()
    val tester = TreehouseTester(this)
    tester.eventListenerFactory = recorder
    val app = tester.loadApp() as RealTreehouseApp<TestAppPresenter>
    app.start()
    var session: Any? = "not asked"
    var eventsAtTheDrop = emptyList<String>()
    recorder.onLoadSuccess = {
      app.close()
      // What the collector does with a result it already holds: the crash was here. Asked here,
      // before the end of the flow can close this Zipline, so only the drop itself can.
      session = app.createCodeSession(recorder.zipline!!)
      eventsAtTheDrop = recorder.events.toList()
    }
    testScheduler.advanceUntilIdle()

    assertThat(session).isNull()
    assertThat(eventsAtTheDrop).containsExactly("loaded", "factory closed", "unloaded")
    recorder.assertDroppedQuietly()
    assertThat(app.zipline.value).isNull()
    assertThat(tester.openTreehouseDispatchersCount).isEqualTo(0)
  }

  /** The loader sent the code and the collector, cancelled, never sees it. */
  @Test
  fun stoppedBetweenTheLoadAndTheSession() = runTest {
    val recorder = Recorder()
    val tester = TreehouseTester(this)
    tester.eventListenerFactory = recorder
    val app = tester.loadApp()
    recorder.onLoadSuccess = { app.stop() }
    app.start()
    testScheduler.advanceUntilIdle()

    assertThat(recorder.events).containsExactly("loaded", "unloaded")
    app.close()
    testScheduler.advanceUntilIdle()
    assertThat(tester.openTreehouseDispatchersCount).isEqualTo(0)
  }

  /** A guard: it would pass without the fix, as the loader closes what it cancels while binding. */
  @Test
  fun guardCancelledWhileBindingServices() = runTest {
    val recorder = Recorder()
    val tester = TreehouseTester(this)
    tester.eventListenerFactory = recorder
    var binding = false
    tester.onBind = {
      binding = true
      awaitCancellation()
    }
    val app = tester.loadApp()
    app.start()
    testScheduler.advanceUntilIdle()
    assertThat(binding).isTrue()

    app.close()
    testScheduler.advanceUntilIdle()

    // The Zipline was made and never handed over: it is closed, and no failure is reported.
    assertThat(recorder.events).containsExactly("factory closed", "unloaded")
    assertThat(tester.openTreehouseDispatchersCount).isEqualTo(0)
  }

  @Test
  fun aFailedLoadIsNotKept() = runTest {
    val recorder = Recorder()
    val tester = TreehouseTester(this)
    tester.eventListenerFactory = recorder
    tester.onBind = { throw IllegalStateException("boom") }
    val app = tester.loadApp() as RealTreehouseApp<TestAppPresenter>
    app.start()
    testScheduler.advanceUntilIdle()

    assertThat(recorder.events)
      .containsExactly("unloaded", "failed java.lang.IllegalStateException: boom with started")
    assertThat(app.unclaimedZiplines).isEmpty()
    app.close()
    testScheduler.advanceUntilIdle()
  }

  /** The app's own `Spec.create` fails: the load failed, nothing is kept of it, and the next one runs. */
  @Test
  fun anExceptionFromCreateIsAFailedLoad() = runTest {
    val recorder = Recorder()
    val tester = TreehouseTester(this)
    tester.eventListenerFactory = recorder
    tester.onCreate = { throw IllegalStateException("boom") }
    val app = tester.loadApp() as RealTreehouseApp<TestAppPresenter>
    app.start()
    testScheduler.advanceUntilIdle()

    // Zipline's own order for a load that failed: unloaded, then failed.
    assertThat(recorder.events)
      .containsExactly("loaded", "unloaded", "failed java.lang.IllegalStateException: boom with started")
    assertThat(app.unclaimedZiplines).isEmpty()
    assertThat(app.zipline.value).isNull()
    LeakWatcher { recorder.zipline!!.also { recorder.zipline = null } }.assertCollected()

    tester.onCreate = {}
    app.stop()
    app.start()
    testScheduler.advanceUntilIdle()
    assertThat(app.zipline.value).isNotNull()

    app.close()
    testScheduler.advanceUntilIdle()
    assertThat(tester.openTreehouseDispatchersCount).isEqualTo(0)
  }

  /** Closed meanwhile: dropped without being told as a failure, as any code that was still loading. */
  @Test
  fun aFailureOfCreateInAnAppThatWasClosedIsDropped() = runTest {
    val recorder = Recorder()
    val tester = TreehouseTester(this)
    tester.eventListenerFactory = recorder
    val app = tester.loadApp()
    tester.onCreate = {
      app.close()
      throw IllegalStateException("boom")
    }
    app.start()
    testScheduler.advanceUntilIdle()

    recorder.assertDroppedQuietly()
    assertThat(tester.openTreehouseDispatchersCount).isEqualTo(0)
  }

  @Test
  fun createContentOnAClosedAppLogsOnce() = runTest {
    val tester = TreehouseTester(this)
    val app = tester.loadApp()
    app.close()
    tester.hostLog.clear()

    tester.content(app)
    tester.content(app)
    testScheduler.advanceUntilIdle()

    assertThat(tester.hostLog)
      .containsExactly("createContent on the closed app test_app: it will never show code")
  }

  /** A guard: it would pass without the fix, as the load is cancelled before a Zipline exists. */
  @Test
  fun guardClosedBeforeTheLoadEnds() = runTest {
    val recorder = Recorder()
    val tester = TreehouseTester(this)
    tester.eventListenerFactory = recorder
    val download = CompletableDeferred<Unit>()
    tester.beforeDownload = { download.await() }
    val app = tester.loadApp()
    app.start()
    testScheduler.advanceUntilIdle()

    app.close()
    download.complete(Unit)
    testScheduler.advanceUntilIdle()

    assertThat(recorder.events).containsExactly("factory closed")
    assertThat(tester.openTreehouseDispatchersCount).isEqualTo(0)
  }

  @Test
  fun closedWhileTheSessionWaitsToBeInstalled() = runTest {
    val recorder = Recorder()
    val gate = Gate(dispatcher())
    val tester = TreehouseTester(this, uiDispatcher = gate)
    tester.eventListenerFactory = recorder
    val app = tester.loadApp()
    app.start()
    gate.holding = true
    testScheduler.advanceUntilIdle()

    app.close()
    testScheduler.advanceUntilIdle()
    // The queued install has not run yet, so the Zipline thread must still be there for it.
    gate.openAfter { assertThat(tester.openTreehouseDispatchersCount).isEqualTo(1) }
    testScheduler.advanceUntilIdle()

    recorder.assertDroppedQuietly()
    assertThat(app.zipline.value).isNull()
    assertThat(tester.openTreehouseDispatchersCount).isEqualTo(0)
  }

  /**
   * The order where the wait for the loads is queued on the UI dispatcher before the install is:
   * the app is closed while the Zipline thread is making the session.
   */
  @Test
  fun closedWhileTheSessionIsBeingMade() = runTest {
    val recorder = Recorder()
    val gate = Gate(dispatcher())
    val tester = TreehouseTester(this, uiDispatcher = gate)
    tester.eventListenerFactory = recorder
    val app = tester.loadApp()
    tester.onCreate = { app.close() }
    app.start()
    gate.holding = true
    testScheduler.advanceUntilIdle()

    // The wait finds the load ended. The install, queued after it, has not run.
    gate.openAfter {
      gate.runOne()
      testScheduler.advanceUntilIdle()
      assertThat(tester.openTreehouseDispatchersCount).isEqualTo(1)
    }
    testScheduler.advanceUntilIdle()

    recorder.assertDroppedQuietly()
    assertThat(app.zipline.value).isNull()
    assertThat(tester.openTreehouseDispatchersCount).isEqualTo(0)
  }

  /** A guard: it would pass without the fix. */
  @Test
  fun guardClosedAfterTheSessionIsRunningThenClosedAgain() = runTest {
    val recorder = Recorder()
    val tester = TreehouseTester(this)
    tester.eventListenerFactory = recorder
    val app = tester.loadApp()
    app.start()
    testScheduler.advanceUntilIdle()

    app.close()
    app.close()
    testScheduler.advanceUntilIdle()

    recorder.assertDroppedQuietly()
    assertThat(app.zipline.value).isNull()
    assertThat(tester.openTreehouseDispatchersCount).isEqualTo(0)
  }

  @Test
  fun aSecondCloseDuringALoadKeepsTheZiplineThread() = runTest {
    val recorder = Recorder()
    val tester = TreehouseTester(this)
    tester.eventListenerFactory = recorder
    val download = CompletableDeferred<Unit>()
    tester.beforeDownload = { download.await() }
    val app = tester.loadApp()
    app.start()
    testScheduler.advanceUntilIdle()

    app.close()
    app.close()
    // The load has not ended yet, so the Zipline thread must still be there for it.
    assertThat(tester.openTreehouseDispatchersCount).isEqualTo(1)
    testScheduler.advanceUntilIdle()

    assertThat(tester.openTreehouseDispatchersCount).isEqualTo(0)
  }

  /** A crashed screen's restart button, or a host's crash restart, can come after the close. */
  @Test
  fun restartAndStartAroundCloseDoNothing() = runTest {
    val recorder = Recorder()
    val tester = TreehouseTester(this)
    tester.eventListenerFactory = recorder
    val app = tester.loadApp()
    app.start()
    testScheduler.advanceUntilIdle()

    app.restart()
    app.close()
    app.restart()
    app.start()
    app.stop()
    testScheduler.advanceUntilIdle()

    assertThat(recorder.events.filter { it.startsWith("failed") || it.startsWith("uncaught") })
      .isEmpty()
    assertThat(recorder.events.count { it == "loaded" })
      .isEqualTo(recorder.events.count { it == "unloaded" })
    assertThat(app.zipline.value).isNull()
    assertThat(tester.openTreehouseDispatchersCount).isEqualTo(0)
  }
}
