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
@file:OptIn(KeliverFrameFoldApi::class, KeliverFrameWidgetApi::class, KeliverFrameMarksApi::class)

package dev.keliver.treehouse

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.hasSize
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEqualTo
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dev.keliver.Modifier
import dev.keliver.protocol.Change
import dev.keliver.protocol.ChildrenChange
import dev.keliver.protocol.ChildrenTag
import dev.keliver.protocol.Create
import dev.keliver.protocol.Event
import dev.keliver.protocol.EventTag
import dev.keliver.protocol.Id
import dev.keliver.protocol.KeliverFrameMarksApi
import dev.keliver.protocol.ModifierElement
import dev.keliver.protocol.ModifierTag
import dev.keliver.protocol.PropertyChange
import dev.keliver.protocol.host.UiEvent
import dev.keliver.protocol.host.UiEventSink
import dev.keliver.widget.FrameOrigin
import dev.keliver.widget.KeliverFrameWidgetApi
import dev.keliver.widget.LaidOutItems
import dev.keliver.widget.TextLine
import dev.keliver.widget.TextLines
import dev.keliver.widget.Widget
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okio.FileSystem

private class FakeScroller(override var atOrigin: Boolean) :
  Widget<Any>,
  FrameOrigin {
  override val value: Any get() = this
  override var modifier: Modifier = Modifier
}

private class FakeText(val lines: Map<Int, List<List<TextLine>>>, val whyNot: String? = null) :
  Widget<Any>,
  TextLines {
  override val value: Any get() = this
  override var modifier: Modifier = Modifier

  override fun lines(propertyTag: Int): List<List<TextLine>>? = lines[propertyTag]

  override fun unmeasuredReason(propertyTag: Int): String? = whyNot
}

/** A lazy list the host laid [laidOut] rows of, in the children group [group]. */
private class FakeLazy(var laidOut: IntRange, val group: Int = 1) :
  Widget<Any>,
  LaidOutItems {
  override val value: Any get() = this
  override var modifier: Modifier = Modifier

  override fun laidOutItems(childrenTag: Int): IntRange? = laidOut.takeIf { childrenTag == group }
}

/** A one-string, one-line [FakeText] value: [chars] placeholder characters. */
private fun oneLine(chars: Int) = listOf(listOf(TextLine(10f, chars, chars)))

private class PlainWidget : Widget<Any> {
  override val value: Any get() = this
  override var modifier: Modifier = Modifier
}

private class FakeEvent(val id: Int, val tag: Int, val args: List<JsonElement> = emptyList()) : UiEvent {
  override fun toProtocol() = Event(Id(id), EventTag(tag), args)
}

/** The string property 1 the frame holds for [nodeId]. */
private fun textOf(frame: StoredFrame, nodeId: Int): String =
  frame.snapshot.changes.filterIsInstance<PropertyChange>()
    .single { it.id.value == nodeId && it.propertyTag.value == 1 }
    .let { (it.value as JsonPrimitive).content }

private class Reasons : FrameRecorderListener {
  val skipped = mutableListOf<String>()
  val written = mutableListOf<Int>()

  override fun writeSkipped(reason: String) {
    skipped += reason
  }

  override fun written(bytes: Int) {
    written += bytes
  }
}

/**
 * NF5 A3c: the recording rule of docs/SHOW_BEFORE_COMPUTE.md 2.3. Every test runs the real
 * `HostProtocolAdapter` over the fold harness's schema (widget 1 Box, 2 Text, 3 not replayable;
 * modifier 8 = a scroller, 7 = an object modifier) beside the recorder, so the batches are the ones a
 * host applies.
 */
class FrameRecorderTest {
  private val parent = scratchDirectory()
  private val dir = parent / "frames"
  private val clock = FakeFrameClock()
  private val random = SequentialRandom()
  private val reasons = Reasons()
  private val host = TestHost()
  private val hostWidgets = mutableMapOf<Int, Widget<*>>()
  private var visible = true
  private var navigated: (FoldNode) -> Boolean = { false }
  private var writer: FrameWriteExecutor = FrameWriteExecutor.Inline

  @AfterTest fun cleanUp() {
    FileSystem.SYSTEM.deleteRecursively(parent, mustExist = false)
  }

  private val rules = testRecordingRules(
    replayableWidgets = setOf(TestSchema.BOX, TestSchema.TEXT),
    replayableModifiers = setOf(7, 8),
    knownWidgetProperties = TestSchema.knownWidgetProperties,
    knownModifierProperties = TestSchema.knownModifierProperties,
    atOriginModifiers = setOf(8),
    blockingWidgetProperties = mapOf(TestSchema.TEXT to setOf(7)),
    textWidgetProperties = mapOf(TestSchema.TEXT to setOf(1)),
  )

  private fun openStore(limits: FrameStoreLimits = FrameStoreLimits(), session: Boolean = true) =
    FrameStore(FileSystem.SYSTEM, dir, "build-1", clock, random.bytes, limits).also {
      if (session) it.session("user-1")
    }

  private fun recorder(
    store: FrameStore = openStore(),
    rules: RecordingRules = this.rules,
    policy: HiddenEntryPolicy = HiddenEntryPolicy.NothingHidden,
    reports: Map<Int, Set<Int>> = emptyMap(),
    sessionCurrent: () -> Boolean = { true },
  ) = FrameRecorder(
    rules = rules,
    store = store,
    cacheName = CACHE,
    key = { baseKey },
    widgets = { hostWidgets.toMap() },
    entryPolicy = policy,
    navigation = { node, _ -> navigated(node) },
    contentVisible = { visible },
    writer = writer,
    reportEvents = reports,
    listener = reasons,
    sessionCurrent = sessionCurrent,
  ).also { it.listeningProvided() }

  /** A batch, the adapter, the layout pass (here: immediate), and the decision. */
  private fun FrameRecorder.feed(batch: List<Change>) {
    onBatch(batch) { host.apply(batch) }
    laidOut()
  }

  private fun FrameRecorder.skippedFor(): String =
    (recording as? FrameRecording.Skipped)?.reason ?: error("expected a skip, got $recording")

  /** Box#1 (marked), a Text#2 child, and the marker's `ready`. */
  private fun screen(ready: Boolean, content: String = "whole"): List<Change> = listOf(
    create(1, TestSchema.BOX),
    modifier(1, cachedFrameElement(content, ready)),
    create(2, TestSchema.TEXT),
    prop(2, TestSchema.TEXT, 1, str("hello")),
    add(1, 1, 2, 0),
    addRoot(1),
  )

  private fun ready(value: Boolean = true, content: String = "whole"): List<Change> =
    listOf(modifier(1, cachedFrameElement(content, value)))

  private fun frameFiles() = FileSystem.SYSTEM.listRecursively(parent).filter { it.name.endsWith(".klvf") }.toList()

  // ---- the rule

  @Test fun writesOnceAtTheFirstReadyEdge() {
    val store = openStore()
    val recorder = recorder(store)
    recorder.feed(screen(ready = false))
    assertThat(recorder.recording).isNull()
    recorder.feed(ready(true))

    assertThat(recorder.recording is FrameRecording.Written).isTrue()
    assertThat(reasons.written).hasSize(1)
    val hit = store.read(CACHE, baseKey) as FrameRead.Hit
    assertThat(textOf(hit.frame, nodeId = 2)).isEqualTo("hello")
    assertThat(reasons.skipped).hasSize(0)
  }

  @Test fun aLaterEdgeDoesNotWrite() {
    val store = openStore()
    val recorder = recorder(store)
    recorder.feed(screen(ready = false))
    recorder.feed(ready(true))
    val before = frameFiles().map { FileSystem.SYSTEM.read(it) { readByteString() } }

    recorder.feed(ready(false)) // a refresh
    recorder.feed(listOf(prop(2, TestSchema.TEXT, 1, str("changed"))))
    recorder.feed(ready(true))

    assertThat(reasons.written).hasSize(1)
    assertThat(reasons.skipped).hasSize(0)
    assertThat(frameFiles().map { FileSystem.SYSTEM.read(it) { readByteString() } }).isEqualTo(before)
    assertThat(recorder.finished).isTrue()
  }

  @Test fun noEdgeNoDecision() {
    val recorder = recorder()
    recorder.feed(screen(ready = false))
    recorder.feed(listOf(prop(2, TestSchema.TEXT, 1, str("more"))))
    assertThat(recorder.recording).isNull()
    assertThat(reasons.skipped).hasSize(0)
  }

  @Test fun markedAndReadyInTheFirstBatchWrites() {
    val recorder = recorder()
    recorder.feed(screen(ready = true))
    assertThat(recorder.recording is FrameRecording.Written).isTrue()
  }

  // ---- the first-batch and structure rules

  @Test fun noMarkInTheFirstBatchIsSkipped() {
    val recorder = recorder()
    recorder.feed(listOf(create(1, TestSchema.BOX), addRoot(1)))
    assertThat(recorder.skippedFor()).isEqualTo("noMark")
    assertThat(reasons.skipped).hasSize(0) // a content that never opted in is silent
    assertThat(frameFiles()).hasSize(0)
  }

  @Test fun twoMarksAreSkipped() {
    val recorder = recorder()
    recorder.feed(
      screen(ready = false) + listOf(
        create(3, TestSchema.BOX),
        modifier(3, cachedFrameElement("whole", false)),
        addRoot(3, index = 1),
      ),
    )
    recorder.feed(ready(true))
    assertThat(recorder.skippedFor()).isEqualTo("multipleMarks")
  }

  @Test fun aMarkThatIsNotTheRootsChildIsSkipped() {
    val recorder = recorder()
    recorder.feed(
      listOf(
        create(1, TestSchema.BOX),
        create(2, TestSchema.BOX),
        modifier(2, cachedFrameElement("whole", true)),
        add(1, 1, 2, 0),
        addRoot(1),
      ),
    )
    assertThat(recorder.skippedFor()).isEqualTo("notRootChild")
    assertThat(frameFiles()).hasSize(0)
  }

  @Test fun anInconsistentBatchIsSkipped() {
    val recorder = recorder()
    recorder.onBatch(listOf(prop(99, TestSchema.TEXT, 1, str("x")))) {}
    assertThat(recorder.skippedFor()).isEqualTo("inconsistent")
  }

  // ---- one blocked write per condition (2.3), each with its reason

  @Test fun condition2ContentHiddenIsNotVisible() {
    val recorder = recorder()
    visible = false
    recorder.feed(screen(ready = true))
    assertThat(recorder.skippedFor()).isEqualTo("notVisible")
  }

  @Test fun condition2MarkInAHiddenEntryIsNotVisible() {
    val recorder = recorder(policy = TestSchema.hiddenWhenFlagged)
    recorder.feed(screen(ready = true) + listOf(prop(1, TestSchema.BOX, 2, JsonPrimitive(true))))
    assertThat(recorder.skippedFor()).isEqualTo("notVisible")
  }

  @Test fun condition3NavigatedInsideARetainedContainer() {
    val recorder = recorder()
    navigated = { it.id.value == 1 }
    recorder.feed(screen(ready = true))
    assertThat(recorder.skippedFor()).isEqualTo("navigatedInside")
  }

  @Test fun condition4InputSeenBeforeTheEdge() {
    val recorder = recorder()
    recorder.feed(screen(ready = false))
    recorder.inputSeen()
    recorder.feed(ready(true))
    assertThat(recorder.skippedFor()).isEqualTo("input")
  }

  @Test fun condition4AnEventBeforeTheEdgeIsInput() {
    val recorder = recorder()
    var delivered = 0
    val sink = recorder.eventSink(UiEventSink { delivered++ })
    recorder.feed(screen(ready = false))
    sink.sendEvent(FakeEvent(2, 5)) // a semantics click: an event, no touch
    recorder.feed(ready(true))
    assertThat(delivered).isEqualTo(1)
    assertThat(recorder.skippedFor()).isEqualTo("input")
  }

  @Test fun condition4AReportEventIsNotInput() {
    val recorder = recorder(reports = mapOf(TestSchema.TEXT to setOf(9)))
    val sink = recorder.eventSink(UiEventSink { })
    recorder.feed(screen(ready = false))
    sink.sendEvent(FakeEvent(2, 9)) // a viewport report
    recorder.feed(ready(true))
    assertThat(recorder.recording is FrameRecording.Written).isTrue()
  }

  @Test fun condition4AnEventOfAnotherTagOnAReportingWidgetIsInput() {
    val recorder = recorder(reports = mapOf(TestSchema.TEXT to setOf(9)))
    val sink = recorder.eventSink(UiEventSink { })
    recorder.feed(screen(ready = false))
    sink.sendEvent(FakeEvent(2, 1))
    recorder.feed(ready(true))
    assertThat(recorder.skippedFor()).isEqualTo("input")
  }

  private val hostReportRules = testRecordingRules(
    replayableWidgets = setOf(TestSchema.BOX, TestSchema.TEXT),
    replayableModifiers = setOf(7, 8),
    knownWidgetProperties = TestSchema.knownWidgetProperties,
    knownModifierProperties = TestSchema.knownModifierProperties,
    reportModifierHandles = mapOf(7 to setOf("w")),
  )

  private fun withHostReportModifier() = screen(ready = false) +
    modifier(2, ModifierElement(ModifierTag(7), JsonObject(mapOf("w" to JsonPrimitive(41)))))

  /** MS4-36 slice 2: a `@HostReport` modifier's payload words and its handle are the host reporting, not input. */
  @Test fun condition4AHostReportOfAModifierIsNotInput() {
    val recorder = recorder(rules = hostReportRules)
    val sink = recorder.eventSink(UiEventSink { })
    recorder.feed(withHostReportModifier())
    sink.sendEvent(FakeEvent(2, 1000, listOf(JsonPrimitive(-1 - 640)))) // a payload word (-1 - w)
    sink.sendEvent(FakeEvent(2, 1000, listOf(JsonPrimitive(41)))) // the handle
    recorder.feed(ready(true))
    assertThat(recorder.recording is FrameRecording.Written).isTrue()
  }

  /** §47: the same report as one event (the tag negated, the handle last), as every host report crosses. */
  @Test fun condition4AHostReportThatCrossesAsOneEventIsNotInput() {
    val recorder = recorder(rules = hostReportRules)
    val sink = recorder.eventSink(UiEventSink { })
    recorder.feed(withHostReportModifier())
    sink.sendEvent(FakeEvent(2, -1000, listOf(JsonPrimitive(-1 - 640), JsonPrimitive(-1 - 480), JsonPrimitive(41))))
    recorder.feed(ready(true))
    assertThat(recorder.recording is FrameRecording.Written).isTrue()
  }

  /** §47: a drag or an accessibility action is one event with words too, and is input: its handle is not a report's. */
  @Test fun condition4AnotherModifiersWordsAsOneEventAreInput() {
    val recorder = recorder(rules = hostReportRules)
    val sink = recorder.eventSink(UiEventSink { })
    recorder.feed(withHostReportModifier())
    sink.sendEvent(FakeEvent(2, -1000, listOf(JsonPrimitive(-1), JsonPrimitive(42))))
    recorder.feed(ready(true))
    assertThat(recorder.skippedFor()).isEqualTo("input")
  }

  @Test fun condition4TheHandleOfAnotherModifierOnTheNodeIsInput() {
    val recorder = recorder(rules = hostReportRules)
    val sink = recorder.eventSink(UiEventSink { })
    recorder.feed(withHostReportModifier())
    sink.sendEvent(FakeEvent(2, 1000, listOf(JsonPrimitive(42)))) // a click's handle, not the report's
    recorder.feed(ready(true))
    assertThat(recorder.skippedFor()).isEqualTo("input")
  }

  @Test fun condition4AModifierEventOnANodeWithoutAHostReportModifierIsInput() {
    val recorder = recorder(rules = hostReportRules)
    val sink = recorder.eventSink(UiEventSink { })
    recorder.feed(screen(ready = false))
    sink.sendEvent(FakeEvent(2, 1000, listOf(JsonPrimitive(-5))))
    recorder.feed(ready(true))
    assertThat(recorder.skippedFor()).isEqualTo("input")
  }

  @Test fun inputAfterTheDecisionChangesNothing() {
    val recorder = recorder()
    recorder.feed(screen(ready = true))
    recorder.inputSeen()
    assertThat(recorder.recording is FrameRecording.Written).isTrue()
    assertThat(reasons.skipped).hasSize(0)
  }

  private fun scrollerBatch(ready: Boolean = true): List<Change> = screen(ready = ready) + listOf(
    create(3, TestSchema.BOX),
    modifier(3, marker(8)),
    add(1, 1, 3, 1),
  )

  @Test fun condition5AScrollerAtItsOriginIsRecorded() {
    val recorder = recorder()
    hostWidgets[3] = FakeScroller(atOrigin = true)
    recorder.feed(scrollerBatch())
    assertThat(recorder.recording is FrameRecording.Written).isTrue()
  }

  @Test fun condition5AScrolledScrollerBlocks() {
    val recorder = recorder()
    hostWidgets[3] = FakeScroller(atOrigin = false)
    recorder.feed(scrollerBatch())
    assertThat(recorder.skippedFor()).isEqualTo("notAtOrigin")
  }

  @Test fun condition5AScrollerTagWithoutFrameOriginBlocks() {
    val recorder = recorder()
    hostWidgets[3] = PlainWidget()
    recorder.feed(scrollerBatch())
    assertThat(recorder.skippedFor()).isEqualTo("noFrameOrigin:${TestSchema.BOX}")
  }

  @Test fun condition5AScrollerWithNoWidgetBlocks() {
    val recorder = recorder()
    recorder.feed(scrollerBatch())
    assertThat(recorder.skippedFor()).isEqualTo("noFrameOrigin:${TestSchema.BOX}")
  }

  @Test fun condition5AWidgetTagThatScrolls() {
    val recorder = recorder(rules = testRecordingRules(replayableWidgets = setOf(1, 2), atOriginWidgets = setOf(TestSchema.TEXT)))
    recorder.feed(screen(ready = true))
    assertThat(recorder.skippedFor()).isEqualTo("noFrameOrigin:${TestSchema.TEXT}")
  }

  @Test fun aScrollerInANotCachedSubtreeIsNotAsked() {
    val recorder = recorder()
    hostWidgets[3] = FakeScroller(atOrigin = false)
    recorder.feed(
      scrollerBatch() + listOf(
        modifier(3, marker(8), marker(dev.keliver.protocol.FrameCacheTags.NOT_CACHED)),
      ),
    )
    assertThat(recorder.recording is FrameRecording.Written).isTrue()
  }

  @Test fun condition6ANotReplayableWidgetBlocks() {
    val recorder = recorder()
    recorder.feed(
      screen(ready = true) + listOf(create(3, TestSchema.OPAQUE), add(1, 1, 3, 1)),
    )
    assertThat(recorder.skippedFor()).isEqualTo("notReplayable:widget:${TestSchema.OPAQUE}")
  }

  @Test fun condition6ANotReplayableModifierBlocks() {
    val recorder = recorder()
    recorder.feed(screen(ready = true) + listOf(modifier(2, marker(9))))
    assertThat(recorder.skippedFor()).isEqualTo("notReplayable:modifier:9")
  }

  @Test fun condition7ABlockingPropertyThatIsTrueBlocks() {
    val recorder = recorder()
    recorder.feed(screen(ready = false))
    recorder.feed(listOf(prop(2, TestSchema.TEXT, 7, JsonPrimitive(true))))
    recorder.feed(ready(true))
    assertThat(recorder.skippedFor()).isEqualTo("refreshing")
  }

  /** MS4-36 slice 2: a `@BlocksFrameWhenPresent` handle (a JSON object on the wire) blocks while present, and not when absent. */
  @Test fun condition7APresentHandleBlocksAndAnAbsentOneDoesNot() {
    val present = recorder()
    present.feed(screen(ready = false))
    present.feed(listOf(prop(2, TestSchema.TEXT, 7, JsonObject(mapOf("id" to JsonPrimitive("r1"))))))
    present.feed(ready(true))
    assertThat(present.skippedFor()).isEqualTo("refreshing")
  }

  @Test fun condition7AnAbsentHandleDoesNotBlock() {
    val absent = recorder()
    absent.feed(screen(ready = false))
    absent.feed(listOf(prop(2, TestSchema.TEXT, 7, JsonNull)))
    absent.feed(ready(true))
    assertThat((absent.recording as? FrameRecording.Skipped)?.reason ?: "stored").isNotEqualTo("refreshing")
  }

  @Test fun condition7AFalseBlockingPropertyDoesNot() {
    val recorder = recorder()
    recorder.feed(screen(ready = false))
    recorder.feed(listOf(prop(2, TestSchema.TEXT, 7, JsonPrimitive(false))))
    recorder.feed(ready(true))
    assertThat(recorder.recording is FrameRecording.Written).isTrue()
  }

  @Test fun theFirstFailedConditionIsTheReason() {
    val recorder = recorder()
    hostWidgets[3] = FakeScroller(atOrigin = false)
    recorder.inputSeen()
    recorder.feed(scrollerBatch() + listOf(create(4, TestSchema.OPAQUE), add(1, 1, 4, 2)))
    assertThat(recorder.skippedFor()).isEqualTo("input") // before notAtOrigin and notReplayable
  }

  // ---- the store's refusals

  @Test fun noSessionIsSkipped() {
    val recorder = recorder(openStore(session = false))
    recorder.feed(screen(ready = true))
    assertThat(recorder.skippedFor()).isEqualTo("noSession")
  }

  // ---- the session moved on (user A's content never lands for B)

  @Test fun aSlowFetchThatBecomesReadyAfterTheSessionChangedRecordsNothing() {
    var current = true
    val recorder = recorder(sessionCurrent = { current })
    recorder.feed(screen(ready = false))
    current = false // session(B) while the content of A still loads
    recorder.feed(ready())
    assertThat(recorder.skippedFor()).isEqualTo("sessionChanged")
    assertThat(frameFiles()).hasSize(0)
  }

  @Test fun aSignOutWhileLoadingRecordsNothing() {
    var current = true
    val recorder = recorder(sessionCurrent = { current })
    current = false // signed out before the first batch of the screen arrives
    recorder.feed(screen(ready = true))
    assertThat(recorder.skippedFor()).isEqualTo("sessionChanged")
    assertThat(frameFiles()).hasSize(0)
  }

  @Test fun aWriteQueuedBeforeTheChangeAndRunAfterItWritesNothing() {
    var current = true
    val queued = mutableListOf<() -> Unit>()
    writer = FrameWriteExecutor { queued += it }
    val recorder = recorder(sessionCurrent = { current })
    recorder.feed(screen(ready = true))
    assertThat(queued.size).isEqualTo(1)
    current = false
    queued.single()()
    assertThat(recorder.skippedFor()).isEqualTo("sessionChanged")
    assertThat(frameFiles()).hasSize(0)
  }

  @Test fun theSameUserAgainChangesNothing() {
    val recorder = recorder(sessionCurrent = { true })
    recorder.feed(screen(ready = true))
    assertThat(recorder.recording is FrameRecording.Written).isTrue()
  }

  @Test fun aFrameOverTheCapIsSkipped() {
    val recorder = recorder(openStore(FrameStoreLimits(maxFrameBytes = 16, maxCacheNameBytes = 64)))
    recorder.feed(screen(ready = true))
    assertThat(recorder.skippedFor()).isEqualTo("sizeCap")
  }

  // ---- Shell and TextLines

  @Test fun shellWithATextLinesWidgetUsesItsLines() {
    val store = openStore()
    val recorder = recorder(store)
    // Two lines of 5 and 7 characters whose fitted placeholders are 2 and 3 characters.
    hostWidgets[2] = FakeText(mapOf(1 to listOf(listOf(TextLine(10f, 5, 2), TextLine(12f, 7, 3)))))
    recorder.feed(screen(ready = true, content = "shell"))
    assertThat(recorder.recording is FrameRecording.Written).isTrue()
    val hit = store.read(CACHE, baseKey) as FrameRead.Hit
    val text = textOf(hit.frame, nodeId = 2)
    assertThat(text.split('\n').map { it.length }).isEqualTo(listOf(2, 3))
    assertThat(text.contains("hello")).isEqualTo(false)
  }

  /** A placeholder line has exactly the fitted count, also where the joining space would end it (5, 10). */
  @Test fun aPlaceholderLineHoldsExactlyTheCountTheWidgetFitted() {
    val store = openStore()
    val recorder = recorder(store)
    hostWidgets[2] = FakeText(mapOf(1 to listOf(listOf(TextLine(40f, 9, 5), TextLine(60f, 12, 10), TextLine(20f, 6, 6)))))
    recorder.feed(screen(ready = true, content = "shell"))
    val hit = store.read(CACHE, baseKey) as FrameRead.Hit
    val lines = textOf(hit.frame, nodeId = 2).split('\n')
    assertThat(lines.map { it.length }).isEqualTo(listOf(5, 10, 6))
    assertThat(lines.none { it.endsWith(" ") }).isEqualTo(true)
  }

  @Test fun shellWithATextWidgetThatReturnsNullBlocks() {
    val recorder = recorder()
    hostWidgets[2] = FakeText(emptyMap())
    recorder.feed(screen(ready = true, content = "shell"))
    assertThat(recorder.skippedFor()).isEqualTo("notMeasured:${TestSchema.TEXT}")
    assertThat(frameFiles()).hasSize(0)
  }

  @Test fun shellWithoutAListeningBlocks() {
    // A host that records without telling the recorder its texts are hooked (no LocalFrameListening): no text
    // measured anything, so no Shell frame, even when the widget would answer.
    val unmarked = FrameRecorder(
      rules = rules,
      store = openStore(),
      cacheName = CACHE,
      key = { baseKey },
      widgets = { hostWidgets.toMap() },
      entryPolicy = HiddenEntryPolicy.NothingHidden,
      navigation = { node, _ -> navigated(node) },
      contentVisible = { visible },
      writer = writer,
      listener = reasons,
    )
    hostWidgets[2] = FakeText(mapOf(1 to oneLine(5)))
    unmarked.feed(screen(ready = true, content = "shell"))
    assertThat(unmarked.skippedFor()).isEqualTo("notMeasured:noListening")
    assertThat(frameFiles()).hasSize(0)
  }

  @Test fun shellWithTooFewStringsBlocks() {
    // A structured value holds two strings; the widget reports lines for one.
    val recorder = recorder()
    hostWidgets[2] = FakeText(mapOf(1 to oneLine(3)))
    recorder.feed(
      listOf(
        create(1, TestSchema.BOX),
        modifier(1, cachedFrameElement("shell", true)),
        create(2, TestSchema.TEXT),
        prop(2, TestSchema.TEXT, 1, kotlinx.serialization.json.JsonArray(listOf(str("ab"), str("cd")))),
        add(1, 1, 2, 0),
        addRoot(1),
      ),
    )
    assertThat(recorder.skippedFor()).isEqualTo("notMeasured:${TestSchema.TEXT}")
  }

  @Test fun shellStructuredValueGetsLinesPerString() {
    val store = openStore()
    val recorder = recorder(store)
    hostWidgets[2] = FakeText(mapOf(1 to (oneLine(2) + oneLine(4))))
    recorder.feed(
      listOf(
        create(1, TestSchema.BOX),
        modifier(1, cachedFrameElement("shell", true)),
        create(2, TestSchema.TEXT),
        prop(2, TestSchema.TEXT, 1, kotlinx.serialization.json.JsonArray(listOf(str("abcdefgh"), str("x")))),
        add(1, 1, 2, 0),
        addRoot(1),
      ),
    )
    assertThat(recorder.recording is FrameRecording.Written).isTrue()
    val hit = store.read(CACHE, baseKey) as FrameRead.Hit
    val value = hit.frame.snapshot.changes.filterIsInstance<PropertyChange>()
      .single { it.id.value == 2 && it.propertyTag.value == 1 }.value as kotlinx.serialization.json.JsonArray
    assertThat(value.map { (it as JsonPrimitive).content.length }).isEqualTo(listOf(2, 4))
  }

  // ---- the edge and the decision are apart (laidOut)

  /** A text widget whose lines are valid only once [layOut] has run. */
  private class LaysOut :
    Widget<Any>,
    TextLines {
    var laid = false
    override val value: Any get() = this
    override var modifier: Modifier = Modifier
    override fun lines(propertyTag: Int): List<List<TextLine>>? = if (laid) oneLine(4) else null
  }

  @Test fun readyEdgeAloneDecidesNothingUntilLaidOut() {
    val store = openStore()
    val recorder = recorder(store)
    val text = LaysOut()
    hostWidgets[2] = text
    val batch = screen(ready = true, content = "shell")
    recorder.onBatch(batch) { host.apply(batch) }
    assertThat(recorder.recording).isNull()
    assertThat(reasons.written).hasSize(0)
    assertThat(reasons.skipped).hasSize(0)
    assertThat(frameFiles()).hasSize(0)

    text.laid = true // the layout pass
    recorder.laidOut()
    assertThat(recorder.recording is FrameRecording.Written).isTrue()
    val hit = store.read(CACHE, baseKey) as FrameRead.Hit
    assertThat(textOf(hit.frame, nodeId = 2).length).isEqualTo(4)
  }

  @Test fun aScrollerPositionRestoredInTheReadyBatchIsSeenAfterLayout() {
    val recorder = recorder()
    val scroller = FakeScroller(atOrigin = true)
    hostWidgets[3] = scroller
    val batch = scrollerBatch()
    recorder.onBatch(batch) { host.apply(batch) }
    scroller.atOrigin = false // the restored position reaches the list state in the layout pass
    recorder.laidOut()
    assertThat(recorder.skippedFor()).isEqualTo("notAtOrigin")
  }

  @Test fun laidOutWithoutAnEdgeDoesNothing() {
    val recorder = recorder()
    recorder.laidOut()
    val batch = screen(ready = false)
    recorder.onBatch(batch) { host.apply(batch) }
    recorder.laidOut()
    assertThat(recorder.recording).isNull()
  }

  @Test fun aBatchBetweenTheEdgeAndLaidOutIsRechecked() {
    val recorder = recorder()
    val first = screen(ready = true)
    recorder.onBatch(first) { host.apply(first) }
    // The next batch is received but not applied yet: laidOut waits.
    val next = listOf(prop(2, TestSchema.TEXT, 7, JsonPrimitive(true)))
    recorder.batchReceived(next)
    recorder.laidOut()
    assertThat(recorder.recording).isNull()
    host.apply(next)
    recorder.batchApplied()
    recorder.laidOut() // decides on the latest state: refreshing
    assertThat(recorder.skippedFor()).isEqualTo("refreshing")
  }

  @Test fun theLayoutWishIsCalledWhenAReadyEdgeStartsToWait() {
    val recorder = recorder()
    var wishes = 0
    recorder.layoutWanted = { wishes++ }
    val loading = screen(ready = false)
    recorder.onBatch(loading) { host.apply(loading) }
    assertThat(wishes).isEqualTo(0) // nothing waits for a layout before the edge
    val edge = ready(true)
    recorder.onBatch(edge) { host.apply(edge) }
    assertThat(wishes).isEqualTo(1)
    recorder.laidOut()
    assertThat(recorder.finished).isTrue()
  }

  @Test fun theLayoutWishIsCalledAgainForABatchThatArrivesBeforeTheLayout() {
    val recorder = recorder()
    var wishes = 0
    recorder.layoutWanted = { wishes++ }
    val first = screen(ready = true)
    recorder.onBatch(first) { host.apply(first) }
    val next = listOf(prop(2, TestSchema.TEXT, 7, JsonPrimitive(false)))
    recorder.onBatch(next) { host.apply(next) }
    // The UI layer restarts its wait on each wish, so the decision follows the newest batch's layout.
    assertThat(wishes).isEqualTo(2)
  }

  @Test fun aBatchThatTakesTheReadyAwayCancelsTheWaitingEdge() {
    val recorder = recorder()
    val first = screen(ready = true)
    recorder.onBatch(first) { host.apply(first) }
    recorder.onBatch(ready(false)) { host.apply(ready(false)) }
    recorder.laidOut()
    // That was the edge condition 1 allows; it is over, so a later edge (a refresh) does not write.
    assertThat(recorder.skippedFor()).isEqualTo("readyWithdrawn")
    recorder.feed(ready(true))
    assertThat(recorder.skippedFor()).isEqualTo("readyWithdrawn")
    assertThat(reasons.written).hasSize(0)
    assertThat(reasons.skipped).containsExactly("readyWithdrawn")
    assertThat(frameFiles()).hasSize(0)
  }

  @Test fun aReadyThatWasNeverWaitingForLayoutCanStillComeAndGo() {
    // Not ready, then ready and decided at once, as with the normal feed: nothing was withdrawn.
    val recorder = recorder()
    recorder.feed(screen(ready = false))
    recorder.feed(ready(false))
    assertThat(recorder.recording).isNull()
    recorder.feed(ready(true))
    assertThat(recorder.recording is FrameRecording.Written).isTrue()
  }

  // ---- the review fixes (A4a): rows laid out, the wish, starvation, the end of the recording

  /** Box#1 (marked) holding [rows] Text children, ids 2.., in its children group 1. */
  private fun list(rows: Int, content: String): List<Change> = buildList {
    add(create(1, TestSchema.BOX))
    add(modifier(1, cachedFrameElement(content, true)))
    for (row in 0 until rows) {
      add(create(2 + row, TestSchema.TEXT))
      add(prop(2 + row, TestSchema.TEXT, 1, str("row $row")))
      add(add(1, 1, 2 + row, row))
    }
    add(addRoot(1))
  }

  private fun StoredFrame.createdIds(): List<Int> = snapshot.changes.filterIsInstance<Create>().map { it.id.value }

  @Test fun aLazyListRecordsOnlyTheRowsTheHostLaidOutInShell() {
    val store = openStore()
    val recorder = recorder(store)
    // Eight rows in the guest's window, two in view; only those two were laid out, so only they have a text layout.
    hostWidgets[1] = FakeLazy(0..1)
    hostWidgets[2] = FakeText(mapOf(1 to oneLine(5)))
    hostWidgets[3] = FakeText(mapOf(1 to oneLine(5)))
    recorder.feed(list(rows = 8, content = "shell"))

    assertThat(recorder.recording is FrameRecording.Written).isTrue()
    val hit = store.read(CACHE, baseKey) as FrameRead.Hit
    assertThat(hit.frame.createdIds()).containsExactly(1, 2, 3)
  }

  @Test fun aLazyListRecordsOnlyTheRowsTheHostLaidOutInWhole() {
    val store = openStore()
    val recorder = recorder(store)
    hostWidgets[1] = FakeLazy(0..2)
    recorder.feed(list(rows = 8, content = "whole"))

    assertThat(recorder.recording is FrameRecording.Written).isTrue()
    val hit = store.read(CACHE, baseKey) as FrameRead.Hit
    assertThat(hit.frame.createdIds()).containsExactly(1, 2, 3, 4)
    assertThat(textOf(hit.frame, nodeId = 4)).isEqualTo("row 2")
  }

  @Test fun aWindowWithNoRowInViewRecordsTheListWithNoRows() {
    val store = openStore()
    val recorder = recorder(store)
    hostWidgets[1] = FakeLazy(IntRange.EMPTY)
    recorder.feed(list(rows = 4, content = "shell"))
    val hit = store.read(CACHE, baseKey) as FrameRead.Hit
    assertThat(hit.frame.createdIds()).containsExactly(1)
  }

  @Test fun aWidgetThatDoesNotReportRowsKeepsEveryRow() {
    val store = openStore()
    val recorder = recorder(store)
    recorder.feed(list(rows = 3, content = "whole"))
    val hit = store.read(CACHE, baseKey) as FrameRead.Hit
    assertThat(hit.frame.createdIds()).containsExactly(1, 2, 3, 4)
  }

  @Test fun aTextInADroppedRowIsNeitherMeasuredNorBlocking() {
    val recorder = recorder()
    hostWidgets[1] = FakeLazy(0..0)
    hostWidgets[2] = FakeText(mapOf(1 to oneLine(5)))
    // Rows 1.. have no widget at all (never laid out): in Shell they would block if the fold kept them.
    recorder.feed(list(rows = 5, content = "shell"))
    assertThat(recorder.recording is FrameRecording.Written).isTrue()
  }

  @Test fun aLaidOutRowWithNoTextLayoutStillBlocks() {
    val recorder = recorder()
    hostWidgets[1] = FakeLazy(0..1)
    hostWidgets[2] = FakeText(mapOf(1 to oneLine(5)))
    // Row 1 was laid out but its text has no lines: that is a real miss.
    recorder.feed(list(rows = 3, content = "shell"))
    assertThat(recorder.skippedFor()).isEqualTo("notMeasured:${TestSchema.TEXT}")
  }

  @Test fun aTextWhosePlaceholderWouldChangeItsHeightHasItsOwnReason() {
    val recorder = recorder()
    hostWidgets[2] = FakeText(emptyMap(), whyNot = "height")
    recorder.feed(screen(ready = true, content = "shell"))
    assertThat(recorder.skippedFor()).isEqualTo("notMeasured:height:${TestSchema.TEXT}")
    assertThat(reasons.skipped).containsExactly("notMeasured:height:${TestSchema.TEXT}")
  }

  @Test fun aWishRaisedWhileNobodyListenedIsRaisedOnceSomeoneDoes() {
    val recorder = recorder()
    // The ready edge comes before the UI layer has attached (or while it re-attaches).
    val first = screen(ready = true)
    recorder.onBatch(first) { host.apply(first) }
    var wishes = 0
    recorder.layoutWanted = { wishes++ }
    assertThat(wishes).isEqualTo(1)
    recorder.laidOut()
    assertThat(recorder.finished).isTrue()

    // Once decided, a new listener is not told to wait for anything.
    recorder.layoutWanted = { wishes++ }
    assertThat(wishes).isEqualTo(1)
  }

  @Test fun aWaitThatNeverEndsIsReportedAsStarvation() {
    val recorder = recorder()
    val first = screen(ready = true)
    recorder.onBatch(first) { host.apply(first) }
    recorder.layoutStarved()
    assertThat(recorder.skippedFor()).isEqualTo("layoutStarved")
    assertThat(reasons.skipped).containsExactly("layoutStarved")
    assertThat(recorder.finished).isTrue()
    recorder.laidOut() // nothing waits any more
    assertThat(frameFiles()).hasSize(0)
  }

  @Test fun starvationWithNothingWaitingChangesNothing() {
    val recorder = recorder()
    recorder.layoutStarved()
    assertThat(recorder.recording).isNull()
    recorder.feed(screen(ready = true))
    assertThat(recorder.recording is FrameRecording.Written).isTrue()
    recorder.layoutStarved()
    assertThat(recorder.recording is FrameRecording.Written).isTrue()
  }

  @Test fun onFinishedIsCalledOnceWhenTheRecorderDecides() {
    var finished = 0
    val written = recorder().also { it.onFinished = { finished++ } }
    written.feed(screen(ready = true))
    assertThat(finished).isEqualTo(1)

    var skippedFinished = 0
    val skipped = recorder().also { it.onFinished = { skippedFinished++ } }
    val other = TestHost()
    val orphan = screen(ready = true).dropLast(1) // never added to the root: not a root child
    skipped.onBatch(orphan) { other.apply(orphan) }
    skipped.laidOut()
    assertThat(skippedFinished).isEqualTo(1)
    skipped.onBatch(ready(true)) { other.apply(ready(true)) }
    skipped.laidOut()
    assertThat(skippedFinished).isEqualTo(1)
  }

  @Test fun listeningEndsAtTheFirstInputAndTheSkipIsStillReportedAtTheEdge() {
    var finished = 0
    val recorder = recorder().also { it.onFinished = { finished++ } }
    recorder.inputSeen()
    assertThat(finished).isEqualTo(1)
    assertThat(recorder.recording).isNull() // the reason is still told at the ready edge
    recorder.inputSeen()
    assertThat(finished).isEqualTo(1) // once
    recorder.feed(screen(ready = true))
    assertThat(recorder.skippedFor()).isEqualTo("input")
  }

  // ---- the writer refuses

  @Test fun aWriterThatRefusesTheTaskFinishesWithIo() {
    writer = FrameWriteExecutor { throw IllegalStateException("shut down") }
    val recorder = recorder()
    recorder.feed(screen(ready = true)) // must not throw into the layout pass
    assertThat(recorder.skippedFor()).isEqualTo("io")
    assertThat(recorder.finished).isTrue()
    assertThat(reasons.skipped).containsExactly("io")
    assertThat(frameFiles()).hasSize(0)
  }

  @Test fun shellWithMoreStringsReportedThanTheValueHoldsBlocks() {
    val recorder = recorder()
    // The value holds one string; the widget reports lines for two.
    hostWidgets[2] = FakeText(mapOf(1 to (oneLine(2) + oneLine(3))))
    recorder.feed(screen(ready = true, content = "shell"))
    assertThat(recorder.skippedFor()).isEqualTo("notMeasured:${TestSchema.TEXT}")
    assertThat(frameFiles()).hasSize(0)
  }

  // ---- the write runs off the calling thread

  @Test fun theEncodeAndWriteRunOnTheWriter() {
    val queued = mutableListOf<() -> Unit>()
    writer = FrameWriteExecutor { queued += it }
    val recorder = recorder()
    recorder.feed(screen(ready = true))
    // The fold is done, but nothing is stored or reported until the writer runs the task.
    assertThat(queued).hasSize(1)
    assertThat(frameFiles()).hasSize(0)
    assertThat(reasons.written).hasSize(0)
    assertThat(recorder.finished).isTrue()
    assertThat(recorder.recording).isNull()
    queued.single()()
    assertThat(frameFiles()).hasSize(1)
    assertThat(recorder.recording is FrameRecording.Written).isTrue()
  }

  @Test fun shellWithATextWidgetThatIsNotTextLinesBlocks() {
    val recorder = recorder()
    hostWidgets[2] = PlainWidget()
    recorder.feed(screen(ready = true, content = "shell"))
    assertThat(recorder.skippedFor()).isEqualTo("notMeasured:${TestSchema.TEXT}")
    assertThat(frameFiles()).hasSize(0)
  }

  @Test fun shellWithNoWidgetForTheTextBlocks() {
    val recorder = recorder()
    recorder.feed(screen(ready = true, content = "shell"))
    assertThat(recorder.skippedFor()).isEqualTo("notMeasured:${TestSchema.TEXT}")
  }

  @Test fun wholeNeedsNoTextLines() {
    val recorder = recorder()
    recorder.feed(screen(ready = true, content = "whole"))
    assertThat(recorder.recording is FrameRecording.Written).isTrue()
  }

  // ---- widgetsUnder (the real adapter)

  @Test fun widgetsUnderListsTheNodeAndItsDescendants() {
    host.apply(screen(ready = false) + listOf(create(5, TestSchema.BOX), add(1, 1, 5, 1), create(6, TestSchema.TEXT), add(5, 1, 6, 0)))
    assertThat(host.widgetsUnder(Id(1)).map { it.id.value }).containsExactly(1, 2, 5, 6)
    assertThat(host.widgetsUnder(Id(5)).map { it.id.value }).containsExactly(5, 6)
    assertThat(host.widgetsUnder(Id(5)).map { it.widgetTag.value }).containsExactly(TestSchema.BOX, TestSchema.TEXT)
    assertThat(host.widgetsUnder(Id(99))).hasSize(0)
  }

  @Test fun widgetsUnderSeesWhatTheRecorderNeeds() {
    val recorder = FrameRecorder(
      rules = rules,
      store = openStore(),
      cacheName = CACHE,
      key = { baseKey },
      widgets = { id ->
        host.widgetsUnder(id).associate { it.id.value to (if (it.id.value == 3) FakeScroller(true) else it.widget) }
      },
      entryPolicy = HiddenEntryPolicy.NothingHidden,
      navigation = RetainedNavigation.NeverNavigated,
      contentVisible = { true },
      writer = FrameWriteExecutor.Inline,
      listener = reasons,
    )
    recorder.listeningProvided()
    recorder.feed(scrollerBatch())
    assertThat(recorder.recording is FrameRecording.Written).isTrue()
  }

  // ---- I11's navigation test

  @Test fun navigationAfterTheFirstWriteChangesNothing() {
    val store = openStore()
    val recorder = recorder(store)
    // A list screen, marked, with two rows; ready arrives with the data.
    recorder.feed(
      listOf(
        create(1, TestSchema.BOX),
        modifier(1, cachedFrameElement("whole", false)),
        create(2, TestSchema.TEXT),
        prop(2, TestSchema.TEXT, 1, str("row one")),
        create(3, TestSchema.TEXT),
        prop(3, TestSchema.TEXT, 1, str("row two")),
        add(1, 1, 2, 0),
        add(1, 1, 3, 1),
        addRoot(1),
      ),
    )
    recorder.feed(ready(true)) // write 1
    assertThat(reasons.written).hasSize(1)
    val files = frameFiles()
    assertThat(files).hasSize(1)
    val write1 = FileSystem.SYSTEM.read(files.single()) { readByteString() }

    // Navigate to a detail: the list goes, a detail comes. Then the app goes to the background:
    // the recorder has no lifecycle hook, and nothing else may write.
    recorder.feed(
      listOf(
        create(10, TestSchema.BOX),
        create(11, TestSchema.TEXT),
        prop(11, TestSchema.TEXT, 1, str("DETAIL-secret")),
        add(10, 1, 11, 0),
        ChildrenChange.Remove(Id.Root, ChildrenTag.Root, 0, false),
        addRoot(10),
      ),
    )
    recorder.feed(listOf(PropertyChange(Id(11), dev.keliver.protocol.WidgetTag(2), dev.keliver.protocol.PropertyTag(1), str("DETAIL-2"))))
    recorder.inputSeen()

    assertThat(reasons.written).hasSize(1)
    assertThat(reasons.skipped).hasSize(0)
    assertThat(frameFiles()).hasSize(1)
    assertThat(FileSystem.SYSTEM.read(frameFiles().single()) { readByteString() }).isEqualTo(write1)
    val hit = store.read(CACHE, baseKey) as FrameRead.Hit
    val ids = hit.frame.snapshot.changes.filterIsInstance<dev.keliver.protocol.Create>().map { it.id.value }
    assertThat(ids).containsExactly(1, 2, 3)
    assertThat(textOf(hit.frame, nodeId = 2)).isEqualTo("row one")
    // (The file body is gzip, so the check is on the decoded ids and texts above, not on bytes.)
  }
}
