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
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThan
import assertk.assertions.isNull
import assertk.assertions.isSameInstanceAs
import kotlin.coroutines.CoroutineContext
import kotlin.test.Test
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.test.runTest

/**
 * The order a production host's start policy PARALLEL meets (PR #249's review, M1): the cached
 * release's load finishes at about the moment the lookup names a different manifest.
 *
 * CodeHost installs a finished load from a block it queues on the UI dispatcher, under the code
 * session's own scope, so stop() does not cancel that block. It asks whether the load it belongs to is
 * still the current one: stop(), and stop() then start(), run before it, discard the load. (The hosts
 * load the speculative release in a TreehouseApp of its own and close() it when they drop it, from when
 * the block only asked whether SOME load was in progress.)
 */
class SpeculativeLoadOrderTest {
  /** The UI dispatcher, holding what is dispatched to it while [closed]; [open] runs that at once, in order. */
  private class Gate(private val delegate: CoroutineDispatcher) : CoroutineDispatcher() {
    var closed = true
      private set
    private val held = ArrayDeque<Runnable>()
    val heldCount: Int get() = held.size

    override fun dispatch(context: CoroutineContext, block: Runnable) {
      if (closed) held.addLast(block) else delegate.dispatch(context, block)
    }

    fun open() {
      closed = false
      while (held.isNotEmpty()) held.removeFirst().run()
    }

    fun openNewestFirst() {
      closed = false
      while (held.isNotEmpty()) held.removeLast().run()
    }
  }

  /** Each successful code load's Zipline, in order, and those of them that were closed. */
  private class Loads : EventListener.Factory {
    val loaded = mutableListOf<Zipline>()
    val unloaded = mutableListOf<Zipline>()

    override fun create(app: TreehouseApp<*>, manifestUrl: String?) = object : EventListener() {
      private var zipline: Zipline? = null

      override fun codeLoadSuccess(manifest: ZiplineManifest, zipline: Zipline, startValue: Any?) {
        this.zipline = zipline
        loaded += zipline
      }

      override fun codeUnloaded() {
        unloaded += zipline!!
      }
    }

    override fun close() {}
  }

  @Test
  fun stopAndStartOnTheSameAppDiscardsTheLoadThatFinishedFirst() = runTest {
    val gate = Gate(dispatcher())
    val loads = Loads()
    val tester = TreehouseTester(this, uiDispatcher = gate)
    tester.eventListenerFactory = loads
    val app = tester.loadApp()

    // The cached load runs to its end; installing it waits on the UI dispatcher.
    app.start()
    testScheduler.advanceUntilIdle()
    assertThat(loads.loaded.size).isEqualTo(1)
    assertThat(gate.heldCount).isGreaterThan(0)

    // The lookup names another manifest: the same app is stopped and started for it, before the
    // UI dispatcher runs the cached load's queued block.
    app.stop()
    app.start()
    gate.open()

    // The cached load was stopped after it loaded: it does not run.
    assertThat(app.zipline.value).isNull()

    // The second load does, and the cached one is closed.
    testScheduler.advanceUntilIdle()
    assertThat(loads.loaded.size).isEqualTo(2)
    assertThat(app.zipline.value).isSameInstanceAs(loads.loaded[1])
    assertThat(loads.unloaded).containsExactly(loads.loaded[0])

    app.stop()
    app.close()
    testScheduler.advanceUntilIdle()
    assertThat(loads.unloaded).containsExactly(loads.loaded[0], loads.loaded[1])
    assertThat(tester.openTreehouseDispatchersCount).isEqualTo(0)
  }

  /** The stale load arrives when the second one already runs: that one stays, and a screen keeps it. */
  @Test
  fun aStoppedLoadThatArrivesLateLeavesTheRunningCodeAlone() = runTest {
    val gate = Gate(dispatcher())
    val loads = Loads()
    val tester = TreehouseTester(this, uiDispatcher = gate)
    tester.eventListenerFactory = loads
    val app = tester.loadApp()
    app.start()
    testScheduler.advanceUntilIdle()
    assertThat(loads.loaded.size).isEqualTo(1)

    // The second load's install runs first, the stopped one's after it.
    app.stop()
    app.start()
    testScheduler.advanceUntilIdle()
    assertThat(loads.loaded.size).isEqualTo(2)
    gate.openNewestFirst()
    assertThat(app.zipline.value).isSameInstanceAs(loads.loaded[1])
    testScheduler.advanceUntilIdle()

    assertThat(app.zipline.value).isSameInstanceAs(loads.loaded[1])
    assertThat(loads.unloaded).containsExactly(loads.loaded[0])
    app.close()
    testScheduler.advanceUntilIdle()
  }

  @Test
  fun aClosedAppNeverInstallsItsLoadAndANewAppRunsOnlyItsOwn() = runTest {
    val gate = Gate(dispatcher())
    val loads = Loads()
    val tester = TreehouseTester(this, uiDispatcher = gate)
    tester.eventListenerFactory = loads

    // The cached release, in an app of its own: it loads; installing it waits.
    val cached = tester.loadApp()
    cached.start()
    testScheduler.advanceUntilIdle()
    assertThat(loads.loaded.size).isEqualTo(1)
    assertThat(gate.heldCount).isGreaterThan(0)

    // The lookup names another manifest: the host closes the cached app and starts a new one.
    cached.stop()
    cached.close()
    val network = tester.loadApp()
    network.start()
    gate.open()

    // The cached load's block found its app stopped and discarded it; the new app runs nothing yet.
    assertThat(cached.zipline.value).isNull()
    assertThat(network.zipline.value).isNull()

    // The new app runs its own load, never the cached one.
    testScheduler.advanceUntilIdle()
    assertThat(loads.loaded.size).isEqualTo(2)
    assertThat(network.zipline.value).isSameInstanceAs(loads.loaded[1])
    assertThat(cached.zipline.value).isNull()

    network.stop()
    network.close()
  }
}
