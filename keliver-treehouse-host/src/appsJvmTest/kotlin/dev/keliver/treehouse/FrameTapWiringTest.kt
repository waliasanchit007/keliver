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
import kotlin.test.Test
import kotlinx.coroutines.test.runTest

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
}
