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
@file:OptIn(KeliverFrameFoldApi::class, ExperimentalTestApi::class, ExperimentalKeliverBackApi::class, KeliverFrameWidgetApi::class, dev.keliver.protocol.KeliverFrameMarksApi::class)

package dev.keliver.treehouse.composeui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
import assertk.assertions.isNotNull
import assertk.assertions.isSameInstanceAs
import dev.keliver.Modifier as RedwoodModifier
import dev.keliver.compose.ExperimentalKeliverBackApi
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
import dev.keliver.treehouse.HostedWidgets
import dev.keliver.treehouse.KeliverFrameFoldApi
import dev.keliver.treehouse.LateHostedWidgets
import dev.keliver.treehouse.RecordingFrameTap
import dev.keliver.treehouse.RecordingRules
import dev.keliver.treehouse.RetainedNavigation
import dev.keliver.widget.FrameOrigin
import dev.keliver.widget.KeliverFrameWidgetApi
import dev.keliver.widget.Widget
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okio.FileSystem
import okio.Path.Companion.toOkioPath

/**
 * NF5 A5, precondition 3 (M6; docs/SHOW_BEFORE_COMPUTE.md, the A5 row): a TalkBack semantics click, a semantics scroll action and a tap
 * in a dialog or popup window block the write, **through the real `TreehouseContent` binding** of a real Compose widget host.
 *
 * [RecordingTapEventTest] drives the same actions through a tap the test built itself. Here the tap is the one `TreehouseContent` binds: the
 * test composes the real `TreehouseContent(frameObserver, frameTap)` (the content's own `TreehouseView`, `ComposeWidgetChildren` and `BackGate`),
 * reads `frameTap` off the view the content bound (the property `TreehouseAppContent` reads when it applies the first batch, and calls
 * `eventSink(...)` on: `FrameTapWiringTest` proves that half with a real guest), and gives the Compose screen the sink that tap wraps. So an
 * action reaches the recorder only if the binding offered the view's tap to the content, as a host does.
 *
 * What stays outside any JVM test here: one test with a real Zipline guest AND Compose widgets, which needs the guest bundle in this module's
 * test classpath (the A12 run and the reference app's emulator route exercise it).
 */
class TreehouseContentTapBindingTest {
  private val platform = FakePlatformBackDispatcher()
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

  private class Harness(val tap: RecordingFrameTap, val recorder: FrameRecorder, val late: LateHostedWidgets, val delivered: MutableList<UiEvent>)

  private fun harness(scrolling: Boolean = false): Harness {
    val dir = Files.createTempDirectory("a5-binding").also { directories.add(it) }.toOkioPath()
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
        atOriginWidgets = if (scrolling) setOf(1) else emptySet(),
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
        reportEvents = emptyMap(),
        reportModifierHandles = emptyMap(),
        widgetLayers = emptyMap(),
        modifierLayers = emptyMap(),
      ),
      store = store,
      cacheName = "binding",
      key = { key },
      widgets = late,
      entryPolicy = HiddenEntryPolicy.NothingHidden,
      navigation = RetainedNavigation.NeverNavigated,
      contentVisible = { true },
      writer = FrameWriteExecutor.Inline,
    )
    recorder.layoutWanted = {}
    return Harness(RecordingFrameTap(recorder, late), recorder, late, mutableListOf())
  }

  private fun Harness.apply(batch: List<Change>) {
    tap.batchReceived(batch)
    tap.batchApplied()
  }

  private fun Harness.ready(): FrameRecording? {
    apply(listOf(marker(ready = true)))
    recorder.laidOut()
    return recorder.recording
  }

  private fun event() = object : UiEvent {
    override fun toProtocol() = Event(Id(1), EventTag(9), emptyList())
  }

  /** What a FrameOrigin widget of a host lazy list answers: whether its state is at the start. */
  private class ListWidget(private val state: () -> LazyListState?) :
    Widget<Any>,
    FrameOrigin {
    override val value: Any get() = this
    override var modifier: RedwoodModifier = RedwoodModifier
    override val atOrigin: Boolean get() = state()?.let { it.firstVisibleItemIndex == 0 && it.firstVisibleItemScrollOffset == 0 } ?: true
  }

  /**
   * Composes the real `TreehouseContent` with the recorder and its tap, next to a screen that draws with the sink of the tap the content
   * bound. [screen] gets that sink once the content has bound its view.
   */
  private fun androidx.compose.ui.test.ComposeUiTest.bound(
    h: Harness,
    screen: @Composable (UiEventSink) -> Unit,
  ): FakeApp {
    val app = FakeApp("guest", platform.received)
    var sink by mutableStateOf<UiEventSink?>(null)
    setContent {
      CompositionLocalProvider(LocalDesktopBackDispatcher provides platform) {
        Box {
          TreehouseContent(
            treehouseApp = app,
            widgetSystem = NoWidgets,
            contentSource = { error("the fake content never asks for a UI") },
            backEnabled = true,
            frameObserver = h.recorder,
            frameTap = h.tap,
          )
          sink?.let { screen(it) }
        }
      }
    }
    waitForIdle()
    // The view the content bound carries the tap (the binding reads it when it applies the first batch): its sink is what a widget is given.
    val view = app.boundViews.keys.single()
    assertThat(view.frameTap).isNotNull()
    assertThat(view.frameTap!!).isSameInstanceAs(h.tap)
    sink = view.frameTap!!.eventSink { h.delivered += it }
    waitForIdle()
    return app
  }

  @Composable
  private fun Screen(sink: UiEventSink) {
    Box {
      Box(Modifier.testTag("button").size(60.dp).clickable { sink.sendEvent(event()) })
      Popup { Box(Modifier.testTag("inPopup").size(60.dp).clickable { sink.sendEvent(event()) }) }
    }
  }

  @Test fun withNoActionTheFrameIsWritten() = runComposeUiTest {
    val h = harness()
    bound(h) { Screen(it) }
    h.apply(firstBatch())
    val recording = h.ready()
    assertTrue(recording is FrameRecording.Written, "control: expected a written frame, was ${(recording as? FrameRecording.Skipped)?.reason}")
  }

  @Test fun aSemanticsClickThroughTheBoundTapIsInput() = runComposeUiTest {
    val h = harness()
    bound(h) { Screen(it) }
    h.apply(firstBatch())

    onNodeWithTag("button").performSemanticsAction(SemanticsActions.OnClick) // TalkBack's double-tap: no pointer event

    assertThat(h.delivered.size).isEqualTo(1) // and the guest still gets it
    assertThat((h.ready() as FrameRecording.Skipped).reason).isEqualTo("input")
  }

  @Test fun aTapInAPopupWindowThroughTheBoundTapIsInput() = runComposeUiTest {
    val h = harness()
    bound(h) { Screen(it) }
    h.apply(firstBatch())

    onNodeWithTag("inPopup").performClick() // a window the root observer never sees

    assertThat(h.delivered.size).isEqualTo(1)
    assertThat((h.ready() as FrameRecording.Skipped).reason).isEqualTo("input")
  }

  @Test fun aSemanticsScrollActionMovesTheHostListAndBlocksTheWrite() = runComposeUiTest {
    val h = harness(scrolling = true)
    var listState: LazyListState? = null
    h.late.set(HostedWidgets { mapOf(1 to ListWidget { listState }) })
    bound(h) {
      val state = rememberLazyListState().also { listState = it }
      LazyColumn(Modifier.size(100.dp).testTag("list"), state = state) { items(50) { Box(Modifier.size(40.dp)) } }
    }
    h.apply(firstBatch())

    // TalkBack's scroll action: no pointer event and no event to the guest, so only the scroller's own origin can say it moved.
    onNode(hasScrollAction()).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 90f) }
    waitForIdle()

    assertThat((h.ready() as FrameRecording.Skipped).reason).isEqualTo("notAtOrigin")
  }

  @Test fun aListLeftAtItsOriginIsWrittenWithTheSameBinding() = runComposeUiTest {
    val h = harness(scrolling = true)
    var listState: LazyListState? = null
    h.late.set(HostedWidgets { mapOf(1 to ListWidget { listState }) })
    bound(h) {
      val state = rememberLazyListState().also { listState = it }
      LazyColumn(Modifier.size(100.dp).testTag("list"), state = state) { items(50) { Box(Modifier.size(40.dp)) } }
    }
    h.apply(firstBatch())

    val recording = h.ready()
    assertTrue(recording is FrameRecording.Written, "control: expected a written frame, was ${(recording as? FrameRecording.Skipped)?.reason}")
  }
}
