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
@file:OptIn(KeliverFrameFoldApi::class, dev.keliver.RedwoodCodegenApi::class)

package dev.keliver.treehouse

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThan
import assertk.assertions.isTrue
import com.example.redwood.testapp.testing.ButtonValue
import com.example.redwood.testapp.testing.TextInputValue
import dev.keliver.protocol.Change
import dev.keliver.protocol.host.UiEvent
import dev.keliver.protocol.host.UiEventSink
import dev.keliver.widget.EventBatch
import kotlin.coroutines.CoroutineContext
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield

/**
 * NF5 A4b (review M6): the REAL wiring of [FrameTap] in the content's binding, with the in-process
 * guest: a batch is seen by `batchReceived` before it is applied and `batchApplied` after, the adapter
 * is announced once, and a widget's event reaches the guest only through the sink the tap wraps (so a
 * semantics action or a dialog's tap is seen, whatever window it came from).
 */
class FrameTapWiringTest {
  private class LogTap(val view: FakeTreehouseView) : FrameTap {
    val log = mutableListOf<String>()
    var wrapped = 0
    var seenEvents = 0

    override fun batchReceived(changes: List<Change>) {
      // The adapter has not applied it yet.
      log += "received(${changes.size}) children=${view.children.widgets.size}"
    }

    override fun batchApplied() {
      log += "applied children=${view.children.widgets.size}"
    }

    override fun adapterCreated(widgets: HostedWidgets) {
      log += "adapterCreated"
    }

    override fun eventSink(delegate: UiEventSink): UiEventSink {
      wrapped++
      return UiEventSink { event: UiEvent ->
        seenEvents++
        delegate.sendEvent(event)
      }
    }
  }

  @Test fun batchesAndEventsGoThroughTheTapInOrder() = runTest {
    val tester = TreehouseTester(this)
    val treehouseApp = tester.loadApp()
    val content = tester.content(treehouseApp)
    val view = tester.view()
    val tap = LogTap(view)
    view.frameTap = tap

    content.bind(view)
    content.awaitContent(1)

    // The adapter is announced before the first batch, the batch is seen before and after it is applied.
    assertThat(tap.log.first()).isEqualTo("adapterCreated")
    assertThat(tap.log.indexOfFirst { it.startsWith("received") }).isGreaterThan(0)
    val received = tap.log.indexOfFirst { it.startsWith("received") }
    assertThat(tap.log[received]).isEqualTo("received(${tap.log[received].substringAfter('(').substringBefore(')')}) children=0")
    assertThat(tap.log[received + 1]).isEqualTo("applied children=1")
    assertThat(tap.log.count { it == "adapterCreated" }).isEqualTo(1)
    assertThat(tap.wrapped).isEqualTo(1)

    // A widget's event reaches the guest through the wrapped sink, and the guest answers.
    val textInput = view.views.single() as TextInputValue
    textInput.onChange!!.invoke("TreehouseTesterTestHappyPathStep2")
    tester.sendFrame()
    content.awaitContent(2)
    assertThat(tap.seenEvents).isGreaterThan(0)
    assertThat((view.views.single() as ButtonValue).text).isEqualTo("This is TreehouseTesterTestHappyPathStep2")
    assertThat(tap.log.last().startsWith("applied")).isTrue()

    treehouseApp.stop()
    treehouseApp.close()
  }

  /**
   * NF5 B4c: what a widget sends inside [EventBatch.together] (a reveal and the click that follows it) reaches the guest through the
   * same sink the tap wraps, in the order it was sent, and the guest then composes once with the last: the first event was not lost
   * and not reordered behind the second.
   */
  @Test fun eventsSentTogetherReachTheGuestInTheOrderTheyWereSent() = runTest {
    val tester = TreehouseTester(this)
    val treehouseApp = tester.loadApp()
    val content = tester.content(treehouseApp)
    val view = tester.view()
    val tap = LogTap(view)
    view.frameTap = tap

    content.bind(view)
    content.awaitContent(1)

    val textInput = view.views.single() as TextInputValue
    val before = tap.seenEvents
    EventBatch.together {
      // The guest switches to the screen each text names: in this order the last one wins; reordered, the first would.
      textInput.onChange!!.invoke("HostFeaturesTestReport")
      textInput.onChange!!.invoke("TreehouseTesterTestHappyPathStep2")
    }
    assertThat(tap.seenEvents).isEqualTo(before + 2)
    tester.sendFrame()
    content.awaitContent(2)
    assertThat((view.views.single() as ButtonValue).text).isEqualTo("This is TreehouseTesterTestHappyPathStep2")

    treehouseApp.stop()
    treehouseApp.close()
  }

  /** Counts what is dispatched on the Zipline dispatcher: one `launch` is one dispatch. */
  private class CountingDispatcher(private val delegate: CoroutineDispatcher) : CoroutineDispatcher() {
    var dispatched = 0
    override fun isDispatchNeeded(context: CoroutineContext): Boolean = delegate.isDispatchNeeded(context)

    override fun dispatch(context: CoroutineContext, block: Runnable) {
      dispatched++
      delegate.dispatch(context, block)
    }
  }

  /**
   * NF5 B4c, the real Zipline service: the events of one [EventBatch.together] leave in ONE task on the Zipline dispatcher, so no
   * guest frame or timer can run between a reveal and the click. Counted at the dispatcher: without `sendTogether` (each event
   * launching on its own, as every other event does) it is two dispatches and this fails.
   */
  @Test fun eventsSentTogetherAreOneTaskOnTheZiplineDispatcher() = runTest {
    lateinit var counting: CountingDispatcher
    val tester = TreehouseTester(this, wrapZiplineDispatcher = { CountingDispatcher(it).also { c -> counting = c } })
    val treehouseApp = tester.loadApp()
    val content = tester.content(treehouseApp)
    val view = tester.view()
    content.bind(view)
    content.awaitContent(1)

    val textInput = view.views.single() as TextInputValue
    val before = counting.dispatched
    EventBatch.together {
      textInput.onChange!!.invoke("HostFeaturesTestReport")
      textInput.onChange!!.invoke("TreehouseTesterTestHappyPathStep2")
    }
    assertThat(counting.dispatched - before).isEqualTo(1)

    // One event outside a batch is one task of its own (the counter counts what it claims to).
    val alone = counting.dispatched
    textInput.onChange!!.invoke("TreehouseTesterTestHappyPathStep2")
    assertThat(counting.dispatched - alone).isEqualTo(1)

    tester.sendFrame()
    content.awaitContent(2)
    treehouseApp.stop()
    treehouseApp.close()
  }

  /** A state report ([event] stands in for its delivery): a newer one replaces one the guest has not taken yet. */
  private class StateReport(val event: UiEvent) : UiEvent {
    override val supersedeKey: Any get() = "state"
    override fun superseding(older: UiEvent): UiEvent = this
    override fun toProtocol() = event.toProtocol()
  }

  /**
   * The content's own bridge: three state reports sent before the guest takes one are ONE task and one Zipline call, with the
   * newest, and a click after them is a task of its own, behind it.
   */
  @Test fun aStateReportTheGuestHasNotTakenIsReplacedByTheNewer() = runTest {
    lateinit var counting: CountingDispatcher
    val tester = TreehouseTester(this, wrapZiplineDispatcher = { CountingDispatcher(it).also { c -> counting = c } })
    val treehouseApp = tester.loadApp()
    val content = tester.content(treehouseApp)
    val view = tester.view()
    view.frameTap = object : FrameTap {
      override fun eventSink(delegate: UiEventSink): UiEventSink = UiEventSink { delegate.sendEvent(StateReport(it)) }
    }
    content.bind(view)
    content.awaitContent(1)

    val textInput = view.views.single() as TextInputValue
    val before = counting.dispatched
    textInput.onChange!!.invoke("HostFeaturesTestReport")
    textInput.onChange!!.invoke("HostFeaturesTestReport")
    textInput.onChange!!.invoke("TreehouseTesterTestHappyPathStep2")
    assertThat(counting.dispatched - before).isEqualTo(1)

    tester.sendFrame()
    content.awaitContent(2)
    assertThat((view.views.single() as ButtonValue).text).isEqualTo("This is TreehouseTesterTestHappyPathStep2")
    treehouseApp.stop()
    treehouseApp.close()
  }

  /**
   * The system's back is not an event of a widget, but a report does not pass it either: what was reported before it reaches the
   * guest before it, and what is reported after it, after it. (Without the seal the newer report takes the older one's place, and
   * the guest's back handler runs with a position that was reported after the press.)
   */
  @Test fun aReportDoesNotPassTheSystemsBack() = runTest {
    val tester = TreehouseTester(this)
    val treehouseApp = tester.loadApp()
    val content = tester.content(treehouseApp)
    val view = tester.view()
    var reports = false
    view.frameTap = object : FrameTap {
      override fun eventSink(delegate: UiEventSink): UiEventSink = UiEventSink { delegate.sendEvent(if (reports) StateReport(it) else it) }
    }
    content.bind(view)
    content.awaitContent(1)
    (view.views.single() as TextInputValue).onChange!!.invoke("SystemBackTestLog")
    tester.sendFrame()
    content.awaitContent(2)
    val back = view.onBackPressedDispatcher as FakeOnBackPressedDispatcher
    while (back.callbacks.isEmpty()) yield()

    reports = true
    val textInput = view.views.single() as TextInputValue
    textInput.onChange!!.invoke("older")
    textInput.onChange!!.invoke("before")
    back.onBack()
    textInput.onChange!!.invoke("after")
    assertThat(List(3) { tester.hostApi.takeMessage() }).isEqualTo(listOf("before", "back", "after"))
    treehouseApp.stop()
    treehouseApp.close()
  }

  /**
   * If the guest throws on the first event of a batch (a `reveal` that fails), the click after it still reaches the guest: each event
   * is delivered on its own, inside the one task.
   */
  @Test fun aFailingFirstEventDoesNotLoseTheSecond() {
    val delivered = mutableListOf<String>()
    val failure = assertFailsWith<IllegalStateException> {
      deliverEach(listOf("reveal", "click")) { event ->
        if (event == "reveal") error("the guest threw on reveal")
        delivered += event
      }
    }
    assertThat(delivered).isEqualTo(listOf("click"))
    assertThat(failure.message).isEqualTo("the guest threw on reveal")
    // Both failing: the first is thrown, the second is kept with it.
    val both = assertFailsWith<IllegalStateException> {
      deliverEach(listOf(1, 2)) { error("failed $it") }
    }
    assertThat(both.message).isEqualTo("failed 1")
    assertThat(both.suppressedExceptions.single().message).isEqualTo("failed 2")
  }
}
