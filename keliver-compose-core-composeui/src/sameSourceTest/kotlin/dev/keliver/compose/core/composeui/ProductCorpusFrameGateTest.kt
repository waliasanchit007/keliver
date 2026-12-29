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
@file:OptIn(KeliverFrameFoldApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.FrameCachePolicy
import dev.keliver.compose.FrameContent
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.cachedFrame
import dev.keliver.compose.core.composeui.samples.guest.generatedCorpus as guestCorpus
import dev.keliver.compose.core.composeui.samples.guest.generatedCorpusOverlays as guestCorpusOverlays
import dev.keliver.compose.core.composeui.samples.guest.generatedCorpusPickers as guestCorpusPickers
import dev.keliver.compose.core.composeui.samples.guest.generatedIconCorpus as guestIconCorpus
import dev.keliver.compose.foundation.layout.Box as GuestBox
import dev.keliver.compose.foundation.layout.fillMaxSize as guestFillMaxSize
import dev.keliver.compose.root.protocol.host.KeliverComposeFrameRules as Rules
import dev.keliver.compose.root.protocol.host.KeliverComposeHostProtocol
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.leaks.LeakDetector
import dev.keliver.protocol.Change
import dev.keliver.protocol.Create
import dev.keliver.protocol.PropertyChange
import dev.keliver.protocol.guest.guestRedwoodVersion
import dev.keliver.protocol.host.HostProtocolAdapter
import dev.keliver.protocol.host.UiChange
import dev.keliver.treehouse.FrameKey
import dev.keliver.treehouse.FrameRead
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
import dev.keliver.treehouse.StateSnapshot
import dev.keliver.treehouse.composeui.CachedFrameContent
import dev.keliver.treehouse.composeui.readCachedFrameResult
import dev.keliver.widget.KeliverFrameWidgetApi
import dev.keliver.widget.compose.ComposeWidgetChildren
import dev.keliver.widget.compose.FrameListening
import dev.keliver.widget.compose.LocalFrameListening
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.TimeSource
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okio.FileSystem
import okio.Path

/**
 * MS4-36 slice 1, a first pass of NF5 A4b's pixel test over the product's corpus (the generated
 * same-source corpus of `CorpusTest`): each sample's guest composable runs in the in-process guest under a
 * root carrying the real `Modifier.cachedFrame`; every batch the guest's protocol adapter produced goes,
 * in order, into one host through the real recorder's tap; the recorder stores the frame at the ready edge; the
 * stored frame is read back and drawn by `CachedFrameContent` in the same window. Its pixels are
 * compared with the live host's.
 *
 * It is a ratchet (review M1 of #448): every sample is listed in `frame-gate/results.txt` by outcome (`equal`,
 * `N differing pixels`, `not recorded: <reason>` when the recorder refuses the screen, `failed: <why>`), and the
 * checked-in `frame-gate.expected.txt` lists what is not equal today. A failed sample, a differing one that is not
 * listed as differing, and one refused for a reason it was not listed with all fail the test; a listed sample that is
 * now equal passes and the test prints how to shrink the list.
 */
@OptIn(ExperimentalTestApi::class, KeliverFrameWidgetApi::class, ExperimentalKeliverHostFeaturesApi::class)
class ProductCorpusFrameGateTest {
  private val hosts = mutableListOf<GuestOnHost>()
  private val directories = mutableListOf<Path>()

  @AfterTest fun cleanUp() {
    hosts.forEach { it.close() }
    hosts.clear()
    directories.forEach { FileSystem.SYSTEM.deleteRecursively(it, mustExist = false) }
  }

  private val rules = RecordingRules(
    replayableWidgets = Rules.replayableWidgets,
    replayableModifiers = Rules.replayableModifiers,
    atOriginWidgets = Rules.atOriginWidgets,
    atOriginModifiers = Rules.atOriginModifiers,
    blockingWidgetProperties = Rules.blockingWidgetProperties,
    blockingModifierProperties = Rules.blockingModifierProperties,
    textWidgetProperties = Rules.textWidgetProperties,
    textModifierProperties = Rules.textModifierProperties,
    neverCachedWidgetProperties = Rules.neverCachedWidgetProperties,
    neverCachedModifierProperties = Rules.neverCachedModifierProperties,
    urlWidgetProperties = Rules.urlWidgetProperties,
    urlModifierProperties = Rules.urlModifierProperties,
    positionKeyWidgetProperties = Rules.positionKeyWidgetProperties,
    positionKeyModifierProperties = Rules.positionKeyModifierProperties,
    knownWidgetProperties = Rules.knownWidgetProperties,
    knownModifierProperties = Rules.knownModifierProperties,
    textPathWidgetProperties = Rules.textPathWidgetProperties,
    textPathModifierProperties = Rules.textPathModifierProperties,
    reportEvents = Rules.reportEvents,
    reportModifierHandles = Rules.reportModifierHandles,
    widgetLayers = Rules.widgetLayers,
    modifierLayers = Rules.modifierLayers,
  )

  private val key = FrameKey(FrameRelease(1, "manifest", "modules"), "engine", "widgets", "schema", "route", "configuration", "variant")

  private val clock = object : FrameStoreClock {
    private val boot = TimeSource.Monotonic.markNow()

    override fun wallMillis() = Clock.System.now().toEpochMilliseconds()

    override fun bootMillis() = boot.elapsedNow().inWholeMilliseconds
  }

  /** The guest's batches of one sample, with the cached-frame marker on a root that is ready from the second step. */
  private fun batchesOf(sample: CorpusEntry, level: FrameContent = FrameContent.Whole): List<List<Change>> {
    var ready by mutableStateOf(false)
    var out: List<List<Change>> = emptyList()
    runSkikoComposeUiTest(size = Size(CORPUS_SLOT_WIDTH.toFloat(), CORPUS_SLOT_HEIGHT.toFloat()), density = Density(1f)) {
      mainClock.autoAdvance = false
      val host = guestOnHost {
        CompositionLocalProvider(LocalHostFeatures provides setOf(KeliverHostFeatures.CACHED_FRAME_1, KeliverHostFeatures.ANIMATED_CONTENT_1, KeliverHostFeatures.RECORDED_DRAW_1)) {
          GuestBox(GuestModifier.guestFillMaxSize().cachedFrame(FrameCachePolicy(level, 12.hours), ready, "Screen")) {
            sample.content()
          }
        }
      }.also { hosts += it }
      repeat(3) { host.pump(it * 16_000_000L) }
      ready = true
      Snapshot.sendApplyNotifications()
      repeat(3) { host.pump((3 + it) * 16_000_000L) }
      out = host.wire.map { Json.decodeFromString(ListSerializer(Change.serializer()), it) }.filter { it.isNotEmpty() }
    }
    return out
  }

  /** Records [batches] through the real recorder and compares the replay with the live host; returns the outcome. */
  private fun gate(
    index: Int,
    id: String,
    batches: List<List<Change>>,
    heightsOnly: Boolean = false,
    onFrame: (dev.keliver.treehouse.StoredFrame) -> Unit = {},
  ): String {
    val dir = (FileSystem.SYSTEM_TEMPORARY_DIRECTORY / "ms436-gate-${Random.nextLong().toULong()}").also {
      FileSystem.SYSTEM.createDirectories(it)
      directories.add(it)
    }
    val random = Random(7)
    var outcome = "failed: never ran"
    runSkikoComposeUiTest(size = Size(CORPUS_SLOT_WIDTH.toFloat(), CORPUS_SLOT_HEIGHT.toFloat()), density = Density(1f)) {
      mainClock.autoAdvance = false
      val protocol = KeliverComposeHostProtocol.create(Json.Default, dev.keliver.protocol.host.ProtocolMismatchHandler.Throwing)
      val widgetSystem = coreWidgetSystem()
      val store = FrameStore(FileSystem.SYSTEM, dir / "s$index", "build-1", clock, randomBytes = { random.nextBytes(it) })
      store.session("user-1")
      val late = LateHostedWidgets()
      val recorder = FrameRecorder(
        rules = rules,
        store = store,
        cacheName = "gate",
        key = { key },
        widgets = late,
        entryPolicy = HiddenEntryPolicy.NothingHidden,
        navigation = RetainedNavigation.NeverNavigated,
        contentVisible = { true },
        writer = FrameWriteExecutor.Inline,
      )
      recorder.layoutWanted = {}
      val tap = RecordingFrameTap(recorder, late)
      recorder.listeningProvided() // TreehouseContent does this when it provides the listening below
      val listening = FrameListening { !recorder.finished }
      val live = ComposeWidgetChildren()
      var replayed by mutableStateOf<dev.keliver.treehouse.StoredFrame?>(null)
      var showReplay by mutableStateOf(false)
      val adapter = HostProtocolAdapter(
        guestVersion = guestRedwoodVersion,
        container = live,
        protocol = protocol,
        widgetSystem = widgetSystem,
        eventSink = tap.eventSink { },
        leakDetector = LeakDetector.none(),
      )
      tap.adapterCreated(HostedWidgets { id -> adapter.widgetsUnderForTest(id) })
      setContent {
        CorpusTheme {
          Box(Modifier.size(CORPUS_SLOT_WIDTH.dp, CORPUS_SLOT_HEIGHT.dp).testTag("slot")) {
            // A height test measures the content as a column wraps it; the pixel gate draws it as the slot holds it.
            val shown: @androidx.compose.runtime.Composable () -> Unit = {
              if (!showReplay) {
                CompositionLocalProvider(LocalFrameListening provides listening) { live.Render() }
              } else {
                CachedFrameContent(
                  frame = replayed,
                  widgetSystem = widgetSystem,
                  hostProtocolFactory = KeliverComposeHostProtocol,
                  guestVersion = guestRedwoodVersion,
                )
              }
            }
            if (heightsOnly) Column(Modifier.testTag("content")) { shown() } else shown()
          }
        }
      }
      try {
        repeat(CORPUS_SETTLE) { mainClock.advanceTimeByFrame() }
        for (batch in batches) {
          val ui = batch.mapNotNull { UiChange.fromProtocol(protocol, it) }
          runOnUiThread {
            tap.batchReceived(batch)
            adapter.sendChanges(ui)
            tap.batchApplied()
          }
          repeat(3) { mainClock.advanceTimeByFrame() }
        }
        repeat(CORPUS_SETTLE) { mainClock.advanceTimeByFrame() }
        runOnUiThread { recorder.laidOut() }
        val recording = recorder.recording
        if (recording !is FrameRecording.Written) {
          outcome = "not recorded: ${(recording as? FrameRecording.Skipped)?.reason ?: recording}"
          return@runSkikoComposeUiTest
        }
        val liveHeight = if (heightsOnly) onNodeWithTag("content").fetchSemanticsNode().size.height else 0
        val liveImage = captureToImage()
        val frame = (readCachedFrameResult(store, "gate", key, StateSnapshot.Id(null)) as? FrameRead.Hit)?.frame
        if (frame == null) {
          outcome = "failed: the store gave no frame back"
          return@runSkikoComposeUiTest
        }
        onFrame(frame)
        runOnUiThread {
          replayed = frame
          showReplay = true
        }
        repeat(CORPUS_SETTLE) { mainClock.advanceTimeByFrame() }
        if (heightsOnly) {
          // `Shell` draws placeholders, so its pixels differ by design; what must not move is the height (I4).
          val replayHeight = onNodeWithTag("content").fetchSemanticsNode().size.height
          outcome = if (replayHeight == liveHeight) "equal" else "heights differ: live $liveHeight px, replayed $replayHeight px"
          return@runSkikoComposeUiTest
        }
        val replayImage = captureToImage()
        val differing = if (liveImage.width to liveImage.height != replayImage.width to replayImage.height) {
          -1
        } else {
          differingPixels(liveImage, replayImage, "frame-gate/$index-diff.png")
        }
        if (differing != 0) {
          saveImage("frame-gate/$index-live.png", liveImage)
          saveImage("frame-gate/$index-replayed.png", replayImage)
        }
        outcome = if (differing == 0) "equal" else "$differing differing pixels"
      } finally {
        runOnUiThread { adapter.close() }
      }
    }
    return outcome
  }

  /**
   * MS4-36 slice 2b, item 3: an `AnnotatedString` text (spans, links, a paragraph style, a surrogate pair) in a `Shell` frame. The
   * recorder asks the renderer for the lines of each string the fold replaces (the text, then each annotation's kind and link
   * target), the fold writes the placeholders, and the replay is as tall as the live host (the placeholder's lines are the text's).
   * A text whose placeholder cannot be as tall is refused (`notMeasured:height`): either outcome keeps the height.
   */
  @Test fun anAnnotatedTextInAShellFrameKeepsItsHeight() {
    if (!corpusEnabled()) return println("corpus: skipped on this platform")
    val samples = listOf(
      CorpusEntry("RichTextPanel") { dev.keliver.compose.core.composeui.samples.guest.RichTextPanel { } },
      CorpusEntry("styledAndLinked") {
        AnnotatedTextInANarrowBox()
      },
    )
    val results = samples.mapIndexed { i, sample ->
      val outcome = try {
        gate(1000 + i, sample.id, batchesOf(sample, FrameContent.Shell), heightsOnly = true)
      } finally {
        hosts.forEach { it.close() }
        hosts.clear()
      }
      sample.id to outcome
    }
    println("annotated text, Shell: $results")
    // The narrow-box sample is recorded (a Shell frame holds it) and keeps its height. The rich-text panel is either recorded
    // and as tall, or refused because one of its texts (an emoji line, a rupee sign: a font whose lines are taller than the
    // placeholder's) cannot have a placeholder of its height: `notMeasured:height`, the fail-closed answer. Anything else is a bug.
    assertEquals("styledAndLinked" to "equal", results.last())
    val rich = results.first().second
    assertTrue(rich == "equal" || rich.startsWith("not recorded: notMeasured:height:"), "the rich-text panel: $rich")
  }

  /**
   * What a differing sample is listed as: the three causes MS4-36 slice 2c accepted, each by the widget that has it, so a sample that
   * differs for ANY other reason is a new line. Each cause is held by a test of its own: a text field drawn empty (the corpus draws
   * its guest's "Sample": `emptyTextFieldsReplayEqualToLive`), `TimeInput`'s hour field focused on the live host and never in a replayed
   * frame (the frame is unfocusable; the only difference is the focus ring, 676 pixels), an indeterminate progress indicator's loop
   * (Material's own timer: it restarts at the replay, the frame cannot hold it).
   */
  private fun differsFor(id: String): String = when {
    id.startsWith("TextField(") || id.startsWith("OutlinedTextField(") || id.startsWith("BasicTextField(") ||
      id.startsWith("SecureTextField(") || id.startsWith("OutlinedSecureTextField(") -> "differs: typed text"
    id.startsWith("TimeInput(") -> "differs: focus ring"
    id.startsWith("CircularProgressIndicator(") || id.startsWith("LinearProgressIndicator(") -> "differs: indeterminate loop"
    else -> "differs"
  }

  /**
   * The most differing pixels a sample may have for the cause [differsFor] names (null: no cause is named, the expected list alone
   * rules). Measured on the JVM (2026-12, 360 x 640 dp slot) and rounded up by half, for the platforms' text rendering: a
   * regression is a different, larger picture, which the cause's own words must not excuse (review of #496). The empty text fields'
   * `#defaults` and `#factory` forms differ by the guest's "Sample" (395 px); the `#explicit` forms set a label, a placeholder and
   * more, so more is drawn without the typed text (5.5 to 6.0 thousand); `TimeInput` by its focus ring (676 px); the indicators
   * by the arc's phase.
   */
  private fun differsBound(id: String): Int? {
    val explicit = id.endsWith("#explicit")
    val state = id.contains("(state,")
    return when {
      id.startsWith("BasicTextField(") -> if (explicit) 650 else 500 // 423, 320
      // MS4-17e: the secure fields: the guest's "Sample" drawn as bullets (667, 653 px on the JVM; `emptyTextFieldsReplayEqualToLive`
      // holds that an empty one replays equal); the `#explicit` forms as the text fields'.
      (id.startsWith("SecureTextField(") || id.startsWith("OutlinedSecureTextField(")) && !explicit -> 1000
      id.startsWith("OutlinedTextField(") || id.startsWith("TextField(") || id.startsWith("SecureTextField(") || id.startsWith("OutlinedSecureTextField(") -> when {
        !explicit -> 600 // 395
        id.startsWith("OutlinedTextField(") -> if (state) 9000 else 8500 // 6002, 5696
        else -> if (state) 8800 else 8300 // 5858, 5552
      }
      id.startsWith("TimeInput(") -> 1000 // 676
      id.startsWith("CircularProgressIndicator(") -> if (explicit) 650 else 200 // 435, 131
      id.startsWith("LinearProgressIndicator(") -> if (explicit) 420 else 360 // 280, 236
      else -> null
    }
  }

  /**
   * MS4-36 slice 2c, item (4) (NF5's decision 14): the six text-field forms (Material 3 `TextField` and `OutlinedTextField`, and
   * `BasicTextField`, each with a `String` value and with a `TextFieldState`) are recorded and drawn EMPTY from a stored frame.
   * (1) Empty on the guest: the replay is pixel-equal to the live host, so the only difference the corpus lists (the guest's "Sample")
   * is the typed text. (2) With typed text, the frame is still recorded, in both levels, and holds neither the value nor the state's
   * wire (`initialText`): the text is never stored. (3) A `Shell` frame has the live host's height (I4).
   */
  @Test fun emptyTextFieldsReplayEqualToLive() {
    if (!corpusEnabled()) return println("corpus: skipped on this platform")
    val empty = CorpusEntry("emptyTextFields") { TextFieldsHolding("") }
    val typed = CorpusEntry("typedTextFields") { TextFieldsHolding(TYPED) }

    assertEquals("equal", run1(2000, empty.id, batchesOf(empty)))

    for ((i, level) in listOf(FrameContent.Whole, FrameContent.Shell).withIndex()) {
      var stored = ""
      var answeredStored = listOf<String>()
      val outcome = run1(
        2010 + i,
        typed.id,
        batchesOf(typed, level),
        onFrame = {
          stored = it.snapshot.changes.toString()
          // The count of handled value changes (about one per keystroke) would reveal how long the typed text is (review of #496):
          // it is `@NeverCached`, so no change of a text field's `valueAnswered` is stored, at either level.
          val widgetOf = it.snapshot.changes.filterIsInstance<Create>().associate { c -> c.id to c.tag.value }
          answeredStored = it.snapshot.changes.filterIsInstance<PropertyChange>()
            .filter { c -> ANSWERED_TAGS[widgetOf[c.id]] == c.propertyTag.value }.map { c -> c.toString() }
        },
      )
      assertTrue(outcome.endsWith("differing pixels"), "$level: recorded, drawn without the typed text: $outcome")
      assertTrue(stored.isNotEmpty() && TYPED !in stored, "$level: the typed text is not stored")
      assertEquals(emptyList(), answeredStored, "$level: the typed length (valueAnswered) is not stored")
    }

    assertEquals("equal", run1(2020, typed.id, batchesOf(typed, FrameContent.Shell), heightsOnly = true))
  }

  /**
   * MS4-36 slice 2c, item (9): an indeterminate progress indicator is Material's own timer, so a stored frame cannot hold it: it replays
   * at the loop's start (the pixels differ in the arc's phase: listed in the ratchet as `differs: indeterminate loop`). What I4 asks
   * is kept: the frame is as tall as the live host's, so nothing below it moves at the hand-off.
   */
  @Test fun indeterminateIndicatorsKeepTheirSize() {
    if (!corpusEnabled()) return println("corpus: skipped on this platform")
    val spinners = CorpusEntry("indeterminateIndicators") { IndeterminateIndicators() }
    for ((i, level) in listOf(FrameContent.Whole, FrameContent.Shell).withIndex()) {
      assertEquals("equal", run1(2030 + i, spinners.id, batchesOf(spinners, level), heightsOnly = true), "$level")
    }
  }

  /**
   * MS4-36 slice 2d, item (8): the three recorded draw scopes and `Modifier.semantics {}` are replayable, with text paths into their JSON
   * blocks. (1) `Whole`: the frame is recorded and replays pixel-equal to the live host (a drawn text, a layer's alpha, content drawn
   * over), and stores the guest's text. (2) `Shell`: the same frame stores none of the guest's drawn or described text (a drawn text, a
   * content description, a test tag, an action's label), and keeps its height. (3) With no text, a `Shell` frame is pixel-equal to the
   * live host: the blocks' commands survive the fold, only their text is replaced. A size report or a semantics action is not input
   * (`@HostReport`, the actions' replayed-frame rule): the screen is recorded at all.
   */
  @Test fun theDrawScopesAndSemanticsReplayAndShellKeepsNoGuestText() {
    if (!corpusEnabled()) return println("corpus: skipped on this platform")
    val drawn = CorpusEntry("drawnAndDescribed") { DrawnAndDescribedBoxes() }
    val shapes = CorpusEntry("drawnShapesOnly") { DrawnAndDescribedBoxes(withText = false) }
    fun bytes(frame: dev.keliver.treehouse.StoredFrame) =
      Json.encodeToString(dev.keliver.protocol.SnapshotChangeList.serializer(), frame.snapshot)

    var whole = ""
    assertEquals("equal", run1(2040, drawn.id, batchesOf(drawn, FrameContent.Whole), onFrame = { whole = bytes(it) }))
    for (secret in drawnTextSecrets) assertTrue(secret in whole, "Whole keeps '$secret': ${whole.take(3000)}")

    var shell = ""
    assertEquals("equal", run1(2041, drawn.id, batchesOf(drawn, FrameContent.Shell), heightsOnly = true, onFrame = { shell = bytes(it) }))
    assertTrue(shell.isNotEmpty() && "block" in shell, "the Shell frame holds the draw blocks")
    for (secret in drawnTextSecrets) assertTrue(secret !in shell, "Shell stores no '$secret'")

    assertEquals("equal", run1(2042, shapes.id, batchesOf(shapes, FrameContent.Shell)), "no text: a Shell frame draws what the live host draws")
  }

  private fun run1(index: Int, id: String, batches: List<List<Change>>, heightsOnly: Boolean = false, onFrame: (dev.keliver.treehouse.StoredFrame) -> Unit = {}): String =
    try {
      gate(index, id, batches, heightsOnly, onFrame)
    } finally {
      hosts.forEach { it.close() }
      hosts.clear()
    }

  @Test fun theProductCorpusReplayedAgainstLive() {
    if (!corpusEnabled()) return println("corpus: skipped on this platform")
    val guest = guestCorpus + guestCorpusPickers + guestCorpusOverlays + guestIconCorpus
    val results = mutableListOf<Pair<String, String>>()
    for ((i, sample) in guest.withIndex()) {
      val outcome = try {
        gate(i, sample.id, batchesOf(sample))
      } catch (e: Throwable) {
        "failed: ${e::class.simpleName}: ${e.message?.lineSequence()?.firstOrNull()?.take(160)}"
      } finally {
        hosts.forEach { it.close() }
        hosts.clear()
      }
      results += sample.id to outcome
    }
    ratchet(results, "frame-gate.expected.txt", "frame-gate")
  }

  /**
   * MS4-36 slice 2c, item (10): I4's height equality over the whole corpus. Every sample is recorded at the `Shell` level (every text
   * of it a placeholder) and replayed; the frame must be exactly as tall as the live host's, so nothing below it moves at the hand-off.
   * Each generated text-bearing widget and property is drawn by some sample (the explicit samples set every parameter), so this is the
   * height test for all of them: a text whose placeholder cannot be as tall is refused (`not recorded: notMeasured:height:<widget>`),
   * which is the fail-closed answer; a replay of another height is a failure. A ratchet like the pixel pass's
   * (`frame-gate-shell.expected.txt`), and no sample may differ in height.
   */
  @Test fun theProductCorpusAtShellKeepsEveryHeight() {
    if (!corpusEnabled()) return println("corpus: skipped on this platform")
    val guest = guestCorpus + guestCorpusPickers + guestCorpusOverlays + guestIconCorpus
    val results = mutableListOf<Pair<String, String>>()
    for ((i, sample) in guest.withIndex()) {
      val outcome = try {
        gate(5000 + i, sample.id, batchesOf(sample, FrameContent.Shell), heightsOnly = true)
      } catch (e: Throwable) {
        "failed: ${e::class.simpleName}: ${e.message?.lineSequence()?.firstOrNull()?.take(160)}"
      } finally {
        hosts.forEach { it.close() }
        hosts.clear()
      }
      results += sample.id to outcome
    }
    assertEquals(emptyList(), results.filter { it.second.startsWith("heights differ") }, "samples whose Shell frame is not as tall as the live host's (I4)")
    ratchet(results, "frame-gate-shell.expected.txt", "frame-gate-shell")
  }

  /** The ratchet over [results] against [expectedFile] (see the class comment); writes `<artifact>/results.txt` and `expected.new.txt`. */
  private fun ratchet(results: List<Pair<String, String>>, expectedFile: String, artifact: String) {
    // A pixel count is normalised ("differs"): it varies with the platform's text rendering, the ratchet is on the sample.
    val kinds = results.map { (id, outcome) -> id to if (outcome.endsWith("differing pixels")) differsFor(id) else outcome }
    val report = results.joinToString("\n") { "${it.first}\t${it.second}" }
    writeArtifact("$artifact/results.txt", report.encodeToByteArray())
    // What is not equal today, in the expected file's own format: the file to copy over it to shrink the list.
    val current = kinds.filter { it.second != "equal" }.sortedBy { it.first }.joinToString("\n", postfix = "\n") { "${it.first}\t${it.second}" }
    writeArtifact("$artifact/expected.new.txt", current.encodeToByteArray())
    val equal = results.count { it.second == "equal" }
    val differing = kinds.count { it.second.startsWith("differs") }
    val notRecorded = results.count { it.second.startsWith("not recorded") }
    val failed = results.count { it.second.startsWith("failed") }
    println("frame gate: ${results.size} samples, $equal equal, $differing differ, $notRecorded not recorded, $failed failed")
    assertTrue(results.isNotEmpty())
    assertEquals(results.size, equal + differing + notRecorded + failed)

    // The ratchet (MS4-36, review M1). The expected list may only shrink: a sample that fails, differs, or is
    // refused for a new reason fails here; a sample that is now equal, or no longer refused, is fine.
    assertEquals(emptyList(), results.filter { it.second.startsWith("failed") }, "samples that failed to run")
    // A named cause excuses only its own size of difference (review of #496): more pixels than the bound is a regression.
    val overBound = results.filter { (id, outcome) ->
      val bound = differsBound(id)
      val pixels = outcome.substringBefore(' ').toIntOrNull() ?: Int.MAX_VALUE // -1: the pictures differ in size
      outcome.endsWith("differing pixels") && bound != null && (pixels < 0 || pixels > bound)
    }
    assertEquals(emptyList(), overBound, "samples that differ by more pixels than the cause named for them explains (differsBound)")
    val expected = expectedList(expectedFile).filter { it.isNotBlank() }.associate { line ->
      line.substringBefore('\t') to line.substringAfter('\t')
    }
    val worse = kinds.filter { (id, kind) -> kind != "equal" && expected[id] != kind }.map { "${it.first}: ${it.second} (expected ${expected[it.first] ?: "equal"})" }
    val shrunk = kinds.filter { (id, kind) -> kind == "equal" && id in expected }.map { it.first }
    if (shrunk.isNotEmpty()) {
      println(
        "$artifact: ${shrunk.size} expected entries are now equal. To shrink the list, copy " +
          "build/$artifact/expected.new.txt over keliver-compose-core-composeui/$expectedFile:\n  " + shrunk.joinToString("\n  "),
      )
    }
    // Entries for samples that no longer exist would pile up unseen: fail so the list is trimmed.
    val gone = expected.keys.filter { id -> kinds.none { it.first == id } }
    assertEquals(
      emptyList(),
      gone,
      "entries in keliver-compose-core-composeui/$expectedFile for samples that no longer exist: copy " +
        "build/$artifact/expected.new.txt over it",
    )
    assertEquals(
      emptyList(),
      worse,
      "samples whose frame replay is worse than the checked-in expected list (keliver-compose-core-composeui/$expectedFile). " +
        "A sample that SHOULD be refused (a member the recorder never replays, e.g. \"not recorded: notReplayable\") or that is a " +
        "known difference is accepted by copying build/$artifact/expected.new.txt over the list, with the reason in the PR; " +
        "anything else: classify the member in the group's config (or fix the host) rather than adding it.",
    )
  }
}

/** The text the typed-text test puts in every field; it must never reach a stored frame. */
private const val TYPED = "typed 4242"

/** The core schema's `valueAnswered` property tag by widget tag: GenTextField2 (79), GenOutlinedTextField2 (80), GenBasicTextField1 (34). */
private val ANSWERED_TAGS = mapOf(79 to 31, 80 to 31, 34 to 17)

private fun <W : Any> HostProtocolAdapter<W>.widgetsUnderForTest(id: dev.keliver.protocol.Id): Map<Int, dev.keliver.widget.Widget<*>> =
  @OptIn(dev.keliver.protocol.KeliverFrameMarksApi::class)
  widgetsUnder(id).associate { it.id.value to it.widget }
