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

package dev.keliver.compose.gatea.composeui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.FrameCachePolicy
import dev.keliver.compose.FrameContent
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.cachedFrame
import dev.keliver.compose.foundation.layout.Box as GuestBox
import dev.keliver.compose.foundation.layout.Column as GuestColumn
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.lazy.LazyListState as GuestLazyListState
import dev.keliver.compose.gatea.composeui.samples.guest.ItemDetail
import dev.keliver.compose.gatea.composeui.samples.guest.LongList
import dev.keliver.compose.gatea.composeui.samples.guest.SampleCard
import dev.keliver.compose.gatea.composeui.samples.guest.SampleOrders
import dev.keliver.compose.gatea.protocol.host.KeliverComposeGateAFrameRules as Rules
import dev.keliver.compose.gatea.protocol.host.KeliverComposeGateAHostProtocol
import dev.keliver.compose.material3.Text as GuestText
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.layout.composeui.ComposeUiRedwoodLayoutWidgetFactory
import dev.keliver.lazylayout.composeui.ComposeUiRedwoodLazyLayoutWidgetFactory
import dev.keliver.leaks.LeakDetector
import dev.keliver.material.composeui.ComposeUiKeliverMaterialWidgetFactory
import dev.keliver.material.widget.KeliverMaterialWidgetSystem
import dev.keliver.protocol.Change
import dev.keliver.protocol.ChildrenChange
import dev.keliver.protocol.Create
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
import java.nio.file.Files
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okio.FileSystem
import okio.Path.Companion.toOkioPath

/**
 * NF5 A4b's pixel gate (docs/SHOW_BEFORE_COMPUTE.md section 9, appendix C table A): on the prototype's
 * generated widgets, a frame the real recorder stored and `CachedFrameContent` replayed draws **0
 * differing pixels** against the host that applied the guest's batches live, for real multi-batch
 * sequences of the sample screens.
 *
 * **How the sequences are captured.** Each sample screen (`SampleOrders`, `SampleCard`, `LongList`,
 * `ItemDetail`, a loading-then-list screen) is the guest's own composable, run by the in-process guest
 * (`guestOnHost`), as it runs in Zipline but on the JVM. A script changes its state frame by frame
 * (rows added, removed and swapped, a title changed, tags added and dropped, a loading placeholder
 * replaced), and every batch the guest's protocol adapter produces is kept (`GuestOnHost.wire`: the
 * guest's JSON, one entry per batch). The last step sets the screen's `ready`. The screen's root
 * carries the real `Modifier.cachedFrame` (the host feature on), so the marker travels in the batches
 * as it does from a device.
 *
 * **The gate.** The batches go, in order and one at a time, into one host (`HostProtocolAdapter`
 * with the prototype's widgets, drawn at 360 by 640 dp) through the real recorder's tap
 * (`RecordingFrameTap`, `FrameStore` on a temporary directory). At the ready edge the recorder reads
 * the host's widgets and stores the folded frame; the host's pixels at that moment are the "live"
 * image. The frame is read back through `readCachedFrameResult` and drawn by `CachedFrameContent` in the
 * same box; its pixels must equal the live ones. `Whole`, because a `Shell` frame replaces the text on
 * purpose (its height is `ShellHeightTest`'s gate).
 */
@OptIn(ExperimentalTestApi::class, KeliverFrameWidgetApi::class, ExperimentalKeliverHostFeaturesApi::class)
class CachedFramePixelGateTest {
  private val hosts = mutableListOf<GuestOnHost>()
  private val directories = mutableListOf<java.nio.file.Path>()
  private val summary = mutableListOf<String>()

  @AfterTest fun cleanUp() {
    hosts.forEach { it.close() }
    hosts.clear()
    directories.forEach { FileSystem.SYSTEM.deleteRecursively(it.toOkioPath(), mustExist = false) }
  }

  // The guest's reports of its list window are events, not input (2.3, condition 4). Gate A's lazy
  // widgets (tags 14, 15) report through event 13, which the generated FrameRules lists (`@Report`).
  @Test fun generatedRulesListTheLazyListsViewportReports() {
    assertEquals(setOf(13), Rules.reportEvents[14])
    assertEquals(setOf(13), Rules.reportEvents[15])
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
  )

  private val key = FrameKey(FrameRelease(1, "manifest", "modules"), "engine", "widgets", "schema", "route", "configuration", "variant")

  private class Scenario(val name: String, val batches: List<List<Change>>)

  /** Runs [screen] in the guest, applies each script step, and keeps every batch the guest sent. */
  private fun ComposeUiTest.captureWith(
    name: String,
    steps: Steps.() -> Unit,
    screen: @Composable (Steps) -> Unit,
  ): Scenario {
    val script = Steps()
    val host = guestOnHost {
      CompositionLocalProvider(LocalHostFeatures provides setOf(KeliverHostFeatures.CACHED_FRAME_1)) {
        GuestBox(GuestModifier.fillMaxSize().cachedFrame(FrameCachePolicy(FrameContent.Whole, 12.hours), script.ready, "Screen")) {
          screen(script)
        }
      }
    }.also { hosts += it }
    // The first frame, then one batch per scripted step.
    script.step = {
      Snapshot.sendApplyNotifications()
      repeat(3) { host.pump() }
      waitForIdle()
    }
    script.step()
    script.steps()
    script.ready = true
    script.step()
    val decoded = host.wire.map { Json.decodeFromString(ListSerializer(Change.serializer()), it) }.filter { it.isNotEmpty() }
    return Scenario(name, decoded)
  }

  /** The script's state, read by the screen. */
  private class Steps {
    var step: () -> Unit = {}
    var ready by mutableStateOf(false)
    var orders by mutableStateOf(listOf("A-1001" to "Shipped", "A-1002" to "Packed"))
    var rows by mutableStateOf(0)
    var loaded by mutableStateOf(false)
    var tags by mutableStateOf(listOf("gift"))
    var title by mutableStateOf("Ceramic mug set")
  }

  private val widgetSystem by lazy {
    keliverComposeGateAWidgetSystem(
      KeliverMaterialWidgetSystem(
        KeliverMaterial = ComposeUiKeliverMaterialWidgetFactory(coil3.ImageLoader.Builder(coil3.PlatformContext.INSTANCE).build()),
        RedwoodLayout = ComposeUiRedwoodLayoutWidgetFactory(),
        RedwoodLazyLayout = ComposeUiRedwoodLazyLayoutWidgetFactory(),
      ),
    )
  }

  private fun scenarios(): List<ComposeUiTest.() -> Scenario> = listOf(
    {
      captureWith(
        "orders: rows added, one removed, two swapped, then ready",
        steps = {
          orders = orders + listOf("A-1003" to "Out for delivery", "A-1004" to "Delivered", "A-1005" to "Returned")
          step()
          orders = orders.drop(1)
          step()
          orders = listOf(orders[1], orders[0]) + orders.drop(2)
          step()
        },
      ) { s -> SampleOrders(s.orders, onBack = {}, onOpen = {}) }
    },
    {
      captureWith(
        "card: title changes, tags added and dropped",
        steps = {
          tags = tags + listOf("fragile", "heavy")
          step()
          title = "Ceramic mug set, 6 pieces"
          step()
          tags = listOf("heavy")
          step()
        },
      ) { s -> SampleCard(s.title, "3 in stock", s.tags, onOpen = {}) }
    },
    {
      captureWith(
        "loading placeholder replaced by a long list",
        steps = {
          step()
          rows = 12
          loaded = true
          step()
          rows = 40
          step()
        },
      ) { s ->
        GuestColumn(GuestModifier.fillMaxSize()) {
          GuestText("Orders")
          if (!s.loaded) GuestText("Loading…") else LongList(GuestLazyListState(), count = s.rows)
        }
      }
    },
    {
      captureWith(
        "detail screen: the title arrives in two steps",
        steps = {
          title = "Ceramic mug"
          step()
          title = "Ceramic mug set, 6 pieces"
          step()
        },
      ) { s ->
        GuestColumn(GuestModifier.fillMaxSize()) {
          GuestText(s.title)
          ItemDetail(onBack = {}, onAdjust = {}, onReorder = {})
        }
      }
    },
  )

  private val clock = object : FrameStoreClock {
    override fun wallMillis() = System.currentTimeMillis()

    override fun bootMillis() = System.nanoTime() / 1_000_000
  }

  @Test fun replayedFramesDrawZeroDifferingPixelsAgainstLive() = runComposeUiTest {
    val dir = Files.createTempDirectory("nf5-gate").also { directories.add(it) }.toOkioPath()
    val random = Random(7)
    val protocol = KeliverComposeGateAHostProtocol.create(Json.Default, dev.keliver.protocol.host.ProtocolMismatchHandler.Throwing)
    val results = mutableListOf<Triple<String, Int, Int>>()
    var sawMove = false
    var sawRemove = false

    for (build in scenarios()) {
      val scenario = build()
      assertTrue(scenario.batches.size >= 3, "${scenario.name}: a multi-batch sequence, was ${scenario.batches.size}")
      sawMove = sawMove || scenario.batches.any { b -> b.any { it is ChildrenChange.Move } }
      sawRemove = sawRemove || scenario.batches.any { b -> b.any { it is ChildrenChange.Remove } }

      val store = FrameStore(FileSystem.SYSTEM, dir / scenario.name.substringBefore(':').replace(' ', '-'), "build-1", clock, randomBytes = { random.nextBytes(it) })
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
        MaterialTheme {
          Box(Modifier.size(360.dp, 640.dp).testTag("frame")) {
            if (!showReplay) {
              CompositionLocalProvider(LocalFrameListening provides listening) { live.Render() }
            } else {
              CachedFrameContent(
                frame = replayed,
                widgetSystem = widgetSystem,
                hostProtocolFactory = KeliverComposeGateAHostProtocol,
                guestVersion = guestRedwoodVersion,
              )
            }
          }
        }
      }
      waitForIdle()

      for (batch in scenario.batches) {
        val ui = batch.mapNotNull { UiChange.fromProtocol(protocol, it) }
        runOnUiThread {
          tap.batchReceived(batch)
          adapter.sendChanges(ui)
          tap.batchApplied()
        }
        waitForIdle()
      }
      waitForIdle()
      runOnUiThread { recorder.laidOut() }
      val recording = recorder.recording
      assertTrue(recording is FrameRecording.Written, "${scenario.name}: the recorder stored the frame, was ${(recording as? FrameRecording.Skipped)?.reason}")

      val liveImage = onNodeWithTag("frame").captureToImage()
      val frame = (readCachedFrameResult(store, "gate", key, StateSnapshot.Id(null)) as? FrameRead.Hit)?.frame
      assertTrue(frame != null, "${scenario.name}: the store gives the frame back")
      runOnUiThread {
        replayed = frame
        showReplay = true
      }
      waitForIdle()
      val replayImage = onNodeWithTag("frame").captureToImage()
      val slug = scenario.name.substringBefore(':').replace(' ', '-')
      val differing = differingPixels(liveImage, replayImage, "nf5/gate-$slug-diff.png")
      saveImage("nf5/gate-$slug-live.png", liveImage)
      saveImage("nf5/gate-$slug-replayed.png", replayImage)
      results += Triple(scenario.name, scenario.batches.size, differing)
      summary += "${scenario.name}: ${scenario.batches.size} batches, ${scenario.batches.sumOf { it.size }} changes, " +
        "${frame!!.snapshot.changes.count { it is Create }} widgets stored, differing pixels $differing"
      runOnUiThread { adapter.close() }
    }

    summary.forEach(::println)
    writeArtifact("nf5-pixel-gate.txt", summary.joinToString("\n", postfix = "\n").encodeToByteArray())
    assertTrue(sawMove, "the sequences include a Move")
    assertTrue(sawRemove, "the sequences include a Remove")
    for ((name, _, differing) in results) assertEquals(0, differing, "$name: replayed frame equals live pixels")
  }
}

private fun <W : Any> HostProtocolAdapter<W>.widgetsUnderForTest(id: dev.keliver.protocol.Id): Map<Int, dev.keliver.widget.Widget<*>> =
  @OptIn(dev.keliver.protocol.KeliverFrameMarksApi::class)
  widgetsUnder(id).associate { it.id.value to it.widget }
