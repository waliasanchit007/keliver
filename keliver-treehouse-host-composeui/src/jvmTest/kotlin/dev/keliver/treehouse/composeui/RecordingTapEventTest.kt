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
@file:OptIn(KeliverFrameFoldApi::class, ExperimentalTestApi::class, dev.keliver.protocol.KeliverFrameMarksApi::class)

package dev.keliver.treehouse.composeui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import assertk.assertThat
import assertk.assertions.isEqualTo
import dev.keliver.protocol.Change
import dev.keliver.protocol.ChildrenChange
import dev.keliver.protocol.ChildrenTag
import dev.keliver.protocol.Create
import dev.keliver.protocol.Event
import dev.keliver.protocol.EventTag
import dev.keliver.protocol.FrameCacheTags
import dev.keliver.protocol.Id
import dev.keliver.protocol.ModifierChange
import dev.keliver.protocol.ModifierElement
import dev.keliver.protocol.ModifierTag
import dev.keliver.protocol.WidgetTag
import dev.keliver.protocol.host.UiEvent
import dev.keliver.protocol.host.UiEventSink
import dev.keliver.treehouse.FrameKey
import dev.keliver.treehouse.FrameRecorder
import dev.keliver.treehouse.FrameRecording
import dev.keliver.treehouse.FrameRelease
import dev.keliver.treehouse.FrameStore
import dev.keliver.treehouse.FrameStoreClock
import dev.keliver.treehouse.FrameWriteExecutor
import dev.keliver.treehouse.HiddenEntryPolicy
import dev.keliver.treehouse.KeliverFrameFoldApi
import dev.keliver.treehouse.LateHostedWidgets
import dev.keliver.treehouse.RecordingFrameTap
import dev.keliver.treehouse.RecordingRules
import dev.keliver.treehouse.RetainedNavigation
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okio.FileSystem
import okio.Path.Companion.toOkioPath

/**
 * NF5 A4b, the precondition for turning recording on (docs/SHOW_BEFORE_COMPUTE.md 2.3, condition 4):
 * the root observer sees pointer, key and focus events inside the content, but a TalkBack double-tap is
 * a semantics action that calls the widget's handler directly, and a dialog or popup is a separate
 * window the root never sees. Both reach the guest only through the content's event sink, which
 * `RecordingFrameTap.eventSink` wraps, so each blocks the write (`input`). A report is not input.
 *
 * Each test drives real Compose UI semantics and the real recorder (`FrameStore` on a temporary
 * directory) through the tap, with a ready batch after the event: the write must be skipped. The
 * control, with no event, is written.
 */
class RecordingTapEventTest {
  private val directories = mutableListOf<java.nio.file.Path>()

  @AfterTest fun cleanUp() {
    directories.forEach { FileSystem.SYSTEM.deleteRecursively(it.toOkioPath(), mustExist = false) }
  }

  private val key = FrameKey(FrameRelease(1, "m", "d"), "e", "w", "s", "r", "c", "v")

  private fun marker(ready: Boolean) = ModifierChange(
    Id(1),
    listOf(
      ModifierElement(
        ModifierTag(FrameCacheTags.CACHED_FRAME),
        buildJsonObject {
          put("content", "whole")
          put("maxAgeMillis", 60_000L)
          put("ready", ready)
          put("paneTitle", "Screen")
        },
      ),
    ),
  )

  private fun firstBatch(): List<Change> = listOf(
    Create(Id(1), WidgetTag(1)),
    marker(ready = false),
    ChildrenChange.Add(Id.Root, ChildrenTag.Root, Id(1), 0),
  )

  private class Harness(val tap: RecordingFrameTap, val recorder: FrameRecorder, val delivered: MutableList<UiEvent>)

  private fun harness(reportEvents: Map<Int, Set<Int>> = emptyMap()): Harness {
    val dir = Files.createTempDirectory("nf5-tap").also { directories.add(it) }.toOkioPath()
    val store = FrameStore(
      FileSystem.SYSTEM,
      dir,
      "build-1",
      object : FrameStoreClock {
        override fun wallMillis() = 1_000L

        override fun bootMillis() = 1_000L
      },
      randomBytes = { size -> ByteArray(size) { (it * 31 + 7).toByte() } },
    )
    store.session("user")
    val late = LateHostedWidgets()
    val recorder = FrameRecorder(
      rules = RecordingRules(
        replayableWidgets = setOf(1),
        replayableModifiers = emptySet(),
        atOriginWidgets = emptySet(),
        atOriginModifiers = emptySet(),
        blockingWidgetProperties = emptyMap(),
        blockingModifierProperties = emptyMap(),
        textWidgetProperties = emptyMap(),
        textModifierProperties = emptyMap(),
        neverCachedWidgetProperties = emptyMap(),
        neverCachedModifierProperties = emptyMap(),
        urlWidgetProperties = emptyMap(),
        urlModifierProperties = emptyMap(),
        positionKeyWidgetProperties = emptyMap(),
        positionKeyModifierProperties = emptyMap(),
        knownWidgetProperties = emptyMap(),
        knownModifierProperties = emptyMap(),
        textPathWidgetProperties = emptyMap(),
        textPathModifierProperties = emptyMap(),
        reportEvents = reportEvents,
        reportModifierHandles = emptyMap(),
        widgetLayers = emptyMap(),
        modifierLayers = emptyMap(),
      ),
      store = store,
      cacheName = "tap",
      key = { key },
      widgets = late,
      entryPolicy = HiddenEntryPolicy.NothingHidden,
      navigation = RetainedNavigation.NeverNavigated,
      contentVisible = { true },
      writer = FrameWriteExecutor.Inline,
    )
    recorder.layoutWanted = {}
    return Harness(RecordingFrameTap(recorder, late), recorder, mutableListOf())
  }

  private fun Harness.apply(batch: List<Change>) {
    tap.batchReceived(batch)
    tap.batchApplied()
  }

  /** The sink a content hands its adapter, wrapped; every event it takes is delivered on to the guest. */
  private fun Harness.sink(): UiEventSink = tap.eventSink { delivered += it }

  private fun event(id: Int = 1, tag: Int = 9) = object : UiEvent {
    override fun toProtocol() = Event(Id(id), EventTag(tag), emptyList())
  }

  private fun assertWritten(recording: FrameRecording?) {
    assertTrue(recording is FrameRecording.Written, "expected a written frame, was ${(recording as? FrameRecording.Skipped)?.reason}")
  }

  /** The ready batch arrives; the recorder decides after the layout that follows. */
  private fun Harness.ready(): FrameRecording? {
    apply(listOf(marker(ready = true)))
    recorder.laidOut()
    return recorder.recording
  }

  @Composable
  private fun Screen(sink: UiEventSink) {
    Box {
      Box(Modifier.testTag("button").size(60.dp).clickable { sink.sendEvent(event()) })
      Popup { Box(Modifier.testTag("inPopup").size(60.dp).clickable { sink.sendEvent(event()) }) }
    }
  }

  @Test fun withNoEventTheFrameIsWritten() {
    val h = harness()
    h.apply(firstBatch())
    assertWritten(h.ready())
  }

  @Test fun aTalkBackDoubleTapIsInput() = runComposeUiTest {
    val h = harness()
    val sink = h.sink()
    setContent { Screen(sink) }
    h.apply(firstBatch())

    // What TalkBack does: no pointer event, the semantics action calls the handler.
    onNodeWithTag("button").performSemanticsAction(SemanticsActions.OnClick)

    assertThat(h.delivered.size).isEqualTo(1) // the guest still receives it
    assertThat((h.ready() as FrameRecording.Skipped).reason).isEqualTo("input")
  }

  @Test fun aTapInsideAPopupWindowIsInput() = runComposeUiTest {
    val h = harness()
    val sink = h.sink()
    setContent { Screen(sink) }
    h.apply(firstBatch())

    // The popup is a window of its own: the root's pointer observer never sees this tap.
    onNodeWithTag("inPopup").performClick()

    assertThat(h.delivered.size).isEqualTo(1)
    assertThat((h.ready() as FrameRecording.Skipped).reason).isEqualTo("input")
  }

  @Test fun aReportTheGuestListsIsNotInput() = runComposeUiTest {
    val h = harness(reportEvents = mapOf(1 to setOf(9)))
    val sink = h.sink()
    setContent { Screen(sink) }
    h.apply(firstBatch())

    onNodeWithTag("button").performSemanticsAction(SemanticsActions.OnClick) // widget 1, event 9: a report

    assertThat(h.delivered.size).isEqualTo(1)
    assertWritten(h.ready())
  }

  @Test fun anEventAfterTheDecisionChangesNothing() = runComposeUiTest {
    val h = harness()
    val sink = h.sink()
    setContent { Screen(sink) }
    h.apply(firstBatch())
    assertWritten(h.ready())

    onNodeWithTag("button").performSemanticsAction(SemanticsActions.OnClick)

    assertThat(h.delivered.size).isEqualTo(1)
    assertWritten(h.recorder.recording)
  }

  @Test fun aSemanticsScrollMovesTheListAwayFromItsOrigin() = runComposeUiTest {
    // The scroll case needs no sink: a scroll action moves the scroller, and the recorder asks every
    // scroller of the marked subtree for its origin (A4a's FrameOrigin; here the semantics action is
    // what moves it). The test pins that a semantics scroll does move a list the host draws.
    var firstVisibleBefore = -1
    var firstVisibleAfter = -1
    setContent {
      val state = rememberLazyListState()
      LazyColumn(Modifier.size(100.dp).testTag("list"), state = state) {
        items(50) { Box(Modifier.size(40.dp)) }
      }
      firstVisibleAfter = state.firstVisibleItemIndex * 1000 + state.firstVisibleItemScrollOffset
      if (firstVisibleBefore == -1) firstVisibleBefore = firstVisibleAfter
    }
    onNode(hasScrollAction()).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 90f) }
    waitForIdle()
    assertThat(firstVisibleBefore).isEqualTo(0)
    assertThat(firstVisibleAfter != 0).isEqualTo(true)
  }
}
