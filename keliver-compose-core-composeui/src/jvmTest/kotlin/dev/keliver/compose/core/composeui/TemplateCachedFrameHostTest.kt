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
package dev.keliver.compose.core.composeui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.PlatformContext
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.FrameCachePolicy
import dev.keliver.compose.FrameContent
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.animation.Crossfade
import dev.keliver.compose.cachedFrame
import dev.keliver.compose.foundation.layout.Box as GuestBox
import dev.keliver.compose.foundation.layout.fillMaxSize as guestFillMaxSize
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.leaks.LeakDetector
import dev.keliver.protocol.Change
import dev.keliver.protocol.guest.guestRedwoodVersion
import dev.keliver.protocol.host.HostProtocolAdapter
import dev.keliver.protocol.host.ProtocolMismatchHandler
import dev.keliver.protocol.host.UiChange
import dev.keliver.treehouse.FrameAccounts
import dev.keliver.treehouse.FrameKey
import dev.keliver.treehouse.FrameObserver
import dev.keliver.treehouse.FrameRead
import dev.keliver.treehouse.FrameRelease
import dev.keliver.treehouse.FrameStore
import dev.keliver.treehouse.FrameStoreClock
import dev.keliver.treehouse.FrameTap
import dev.keliver.treehouse.FrameWriteExecutor
import dev.keliver.treehouse.HostedWidgets
import dev.keliver.treehouse.KeliverFrameFoldApi
import dev.keliver.widget.KeliverFrameWidgetApi
import dev.keliver.widget.compose.ComposeWidgetChildren
import dev.keliver.widget.compose.FrameListening
import dev.keliver.widget.compose.LocalFrameListening
import hosttemplate.CachedFirstFrame
import hosttemplate.CachedFrameWiring
import hosttemplate.FrameLookup
import hosttemplate.FrameStartMode
import hosttemplate.HostFeatures
import hosttemplate.KeliverCachedFrames
import hosttemplate.LINE_HOST_PROTOCOL_FACTORY
import hosttemplate.LoadingFrameOf
import hosttemplate.cachedBelowFloor
import hosttemplate.frameMayShow
import hosttemplate.installCachedFrames
import hosttemplate.lineWidgetSystem
import hosttemplate.recordedFrameRelease
import inventory.screens.InventoryScreen
import inventory.screens.InventoryScreenBindings
import inventory.screens.ItemScreen
import inventory.screens.ItemScreenBindings
import inventory.screens.StockRow
import java.nio.file.Files
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okio.FileSystem
import okio.Path.Companion.toOkioPath

/**
 * NF5 A5 (docs/SHOW_BEFORE_COMPUTE.md section 9, the A5 row): a host built the way the 0.5 template builds it, on the JVM.
 * Its widget system, protocol, frame rules, store, recorder, hand-off and replay are the template's own files
 * (scripts/templates/production-host/src/line-0.5/kotlin/, compiled into these tests as the package `hosttemplate`), and its screen
 * is the reference app's own 0.5 code (`reference/inventory/app-0.5`, compiled in as written), run by the in-process guest.
 *
 * - **Records and replays.** Start 1 records the item screen's frame at its `ready` edge (the template's recorder, the generated root's
 *   `KeliverComposeFrameRules`); start 2, a new composition over the same store, draws the stored frame over the live content, which has
 *   not received a batch yet, and its pixels equal start 1's live screen (0 differing) and, after the swap, start 2's own live screen.
 * - **The start table** (2.8; decision 8's option (c)): `parallel` draws the frame at once and drops it in the frame a lookup that names
 *   another release arrives; `network-first` draws it only after the lookup names the frame's own manifest; a `codeLoadSuccess` that loaded
 *   another release drops it.
 * - **A screen the recorder refuses** (the inventory list: its search field is not replayable yet, decision 14 / MS4-36 slice 2) records
 *   nothing and says why; the live screen draws as before.
 */
@OptIn(ExperimentalTestApi::class, KeliverFrameWidgetApi::class, ExperimentalKeliverHostFeaturesApi::class, KeliverFrameFoldApi::class)
class TemplateCachedFrameHostTest {
  private val hosts = mutableListOf<GuestOnHost>()
  private val directories = mutableListOf<java.nio.file.Path>()

  /** Nothing installed and nobody signed in: each case starts a fresh process (the object keeps the last account it was told of). */
  @BeforeTest fun freshProcess() = KeliverCachedFrames.uninstall()

  @AfterTest fun cleanUp() {
    hosts.forEach { it.close() }
    hosts.clear()
    directories.forEach { FileSystem.SYSTEM.deleteRecursively(it.toOkioPath(), mustExist = false) }
  }

  private val clock = object : FrameStoreClock {
    override fun wallMillis() = System.currentTimeMillis()

    override fun bootMillis() = System.nanoTime() / 1_000_000
  }
  private val release = FrameRelease(7, "manifest-sha", "module-digest")
  private val event = mutableListOf<String>()

  private fun newStore(): FrameStore {
    val dir = Files.createTempDirectory("a5-template").also { directories.add(it) }.toOkioPath()
    val random = Random(5)
    return FrameStore(FileSystem.SYSTEM, dir, "build-1", clock, randomBytes = { random.nextBytes(it) })
  }

  private fun newWiring(store: FrameStore, writer: FrameWriteExecutor = FrameWriteExecutor.Inline) = CachedFrameWiring(
    store = store,
    cacheName = "app",
    keyFor = {
      onKey()
      FrameKey(it, "engine", "1", "schema", "route", "configuration", "variant")
    },
    cachedRelease = { release },
    report = {
      event += it
      onEvent(it)
    },
    writer = writer,
    nowMillis = { nowMs },
  )

  /** Runs as the wiring reports each word: the seam for a session() call at a step the host does not otherwise reach from a test. */
  private var onEvent: (String) -> Unit = {}

  /** Runs as the wiring is asked for a frame's key (during a composition, before the store is read). */
  private var onKey: () -> Unit = {}

  /** The test's clock for the hand-off's limits: the template reads none (`CachedFrameWiring.nowMillis`). */
  private var nowMs = 0L

  /** This start's state, as the host sets it: the mode, the lookup's step and (when [loaded] is not null) what `codeLoadSuccess` loaded. */
  private fun CachedFrameWiring.primed(mode: FrameStartMode?, lookup: FrameLookup = FrameLookup.Pending, loaded: FrameRelease? = release) = also {
    it.startMode = mode
    it.lookup = lookup
    it.loadedRelease = loaded
  }

  private fun wiringOver(store: FrameStore, mode: FrameStartMode?, lookup: FrameLookup = FrameLookup.Pending, loaded: FrameRelease? = release) =
    newWiring(store).also { KeliverCachedFrames.install(it, FrameAccounts.NONE) }.primed(mode, lookup, loaded)

  private val itemBindings = object : ItemScreenBindings {
    override val name = "Hex bolt M8"
    override val details = "SKU HB-008, bin A-12"
    override val quantityLabel = "In stock: 42"
    override val isLowStock = true
    override val lowStockWarning = "Low stock: reorder soon"
    override val historyLabel = "Last received 3 days ago"

    override fun back() = Unit

    override fun decrement() = Unit

    override fun increment() = Unit

    override fun receive(amount: Int) = Unit
  }

  private val inventoryBindings = object : InventoryScreenBindings {
    override val query = ""
    override val summary = "2 items"
    override val isEmpty = false
    override val emptyMessage = ""
    override val items = listOf(row("1", "Hex bolt M8", "42 in stock"), row("2", "Washer M8", "300 in stock"))

    override fun search(query: String) = Unit

    override fun clearSearch() = Unit

    override fun open(id: String) = Unit

    private fun row(id: String, name: String, stock: String) = object : StockRow {
      override val id = id
      override val name = name
      override val stockLine = stock
    }
  }

  /** The guest's batches of [screen] under a root carrying the real `Modifier.cachedFrame`, ready from the second step. */
  private fun batchesOf(
    features: Set<String> = setOf(KeliverHostFeatures.CACHED_FRAME_1),
    screen: @androidx.compose.runtime.Composable () -> Unit,
  ): List<List<Change>> {
    var ready by mutableStateOf(false)
    var out: List<List<Change>> = emptyList()
    runSkikoComposeUiTest(size = Size(SLOT_WIDTH.toFloat(), SLOT_HEIGHT.toFloat()), density = Density(1f)) {
      mainClock.autoAdvance = false
      val host = guestOnHost {
        CompositionLocalProvider(LocalHostFeatures provides features) {
          GuestBox(GuestModifier.guestFillMaxSize().cachedFrame(FrameCachePolicy(FrameContent.Whole, 12.hours), ready, "Screen")) { screen() }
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

  /** The live content of a template host: what `TreehouseContent` does (the adapter, the tap, the sink), fed by the test. */
  private class LiveFeed {
    val children = ComposeWidgetChildren()
    private var adapter: HostProtocolAdapter<@androidx.compose.runtime.Composable (Modifier) -> Unit>? = null
    private var tap: FrameTap? = null
    private val protocol = LINE_HOST_PROTOCOL_FACTORY.create(Json.Default, ProtocolMismatchHandler.Throwing)
    var widgetSystem: dev.keliver.widget.WidgetSystem<@androidx.compose.runtime.Composable (Modifier) -> Unit>? = null

    val attached: Boolean get() = adapter != null

    fun attach(tap: FrameTap) {
      this.tap = tap
      val a = HostProtocolAdapter(
        guestVersion = guestRedwoodVersion,
        container = children,
        protocol = protocol,
        widgetSystem = widgetSystem!!,
        eventSink = tap.eventSink { },
        leakDetector = LeakDetector.none(),
      )
      adapter = a
      tap.adapterCreated(HostedWidgets { id -> a.widgetsUnderForTest(id) })
    }

    fun send(batch: List<Change>) {
      val ui = batch.mapNotNull { UiChange.fromProtocol(protocol, it) }
      tap!!.batchReceived(batch)
      adapter!!.sendChanges(ui)
      tap!!.batchApplied()
    }

    fun close() = adapter?.close()
  }

  private fun SkikoComposeUiTest.settle() = repeat(SETTLE) { mainClock.advanceTimeByFrame() }

  private fun SkikoComposeUiTest.feed(feed: LiveFeed, batches: List<List<Change>>) {
    for (batch in batches) {
      runOnUiThread { feed.send(batch) }
      repeat(3) { mainClock.advanceTimeByFrame() }
    }
    settle()
  }

  /** One start of a template host: the template's `CachedFirstFrame` around the test's live content. */
  private fun SkikoComposeUiTest.startHost(wiring: CachedFrameWiring, feed: LiveFeed, saved: SaveableStateRegistry? = null): FrameObserver {
    lateinit var observer: FrameObserver
    feed.widgetSystem = lineWidgetSystem(ImageLoader.Builder(PlatformContext.INSTANCE).build())
    setContent {
      CorpusTheme {
        Box(Modifier.size(SLOT_WIDTH.dp, SLOT_HEIGHT.dp).testTag("slot")) {
          CompositionLocalProvider(LocalSaveableStateRegistry provides (saved ?: LocalSaveableStateRegistry.current)) {
            CachedFirstFrame(wiring, feed.widgetSystem!!, Modifier.size(SLOT_WIDTH.dp, SLOT_HEIGHT.dp)) { _, o, tap ->
              observer = o
              if (!feed.attached) feed.attach(tap)
              val listening = FrameListening { !o.finished }
              CompositionLocalProvider(LocalFrameListening provides listening) { feed.children.Render() }
            }
          }
        }
      }
    }
    settle()
    return observer
  }

  private fun readStored(store: FrameStore, of: FrameRelease = release) =
    (store.read("app", FrameKey(of, "engine", "1", "schema", "route", "configuration", "variant")) as? FrameRead.Hit)?.frame

  /** Start 1 of a screen: nothing stored; records at ready. Returns the live screen's pixels. */
  private fun recordStart(
    store: FrameStore,
    batches: List<List<Change>>,
    loaded: FrameRelease? = release,
    mode: FrameStartMode? = FrameStartMode.CacheFirst,
  ): androidx.compose.ui.graphics.ImageBitmap? {
    var image: androidx.compose.ui.graphics.ImageBitmap? = null
    runSkikoComposeUiTest(size = Size(SLOT_WIDTH.toFloat(), SLOT_HEIGHT.toFloat()), density = Density(1f)) {
      mainClock.autoAdvance = false
      val feed = LiveFeed()
      val observer = startHost(wiringOver(store, mode, loaded = loaded), feed)
      feed(feed, batches)
      runOnUiThread { observer.laidOut() }
      image = captureToImage()
      runOnUiThread { feed.close() }
    }
    return image
  }

  /** Pixels that are not the screen's white: a comparison of two blank pictures proves nothing. */
  private fun ink(image: androidx.compose.ui.graphics.ImageBitmap): Int {
    val map = image.toPixelMap()
    var n = 0
    for (y in 0 until map.height) for (x in 0 until map.width) if (map[x, y] != Color.White) n++
    return n
  }

  @Test fun theTemplateRecordsAnAppScreenAndReplaysItAtZeroDifferingPixels() {
    val store = newStore()
    val batches = batchesOf { ItemScreen(itemBindings) }
    assertTrue(batches.size >= 2, "the guest sent ${batches.size} batches")
    val live1 = recordStart(store, batches)!!
    assertTrue(ink(live1) > 2_000, "the live screen has content (${ink(live1)} inked pixels): the comparisons below are not blank against blank")
    assertTrue(event.any { it.startsWith("miss:") }, "start 1 had no frame: $event")
    assertTrue(event.any { it.startsWith("written:") }, "start 1 wrote its frame: $event")
    assertNotNull(readStored(store), "the stored frame reads back with the template's key")

    event.clear()
    runSkikoComposeUiTest(size = Size(SLOT_WIDTH.toFloat(), SLOT_HEIGHT.toFloat()), density = Density(1f)) {
      mainClock.autoAdvance = false
      val feed = LiveFeed()
      val wiring = wiringOver(store, FrameStartMode.CacheFirst)
      val observer = startHost(wiring, feed)
      assertTrue("hit" in event, "start 2 read the stored frame: $event")
      // The frame is up over a live tree that has had no batch: this is the frame's own pixels.
      val frameImage = captureToImage()
      assertEquals(0, differingPixels(live1, frameImage, "template-a5/frame-vs-live1.png"), "the replayed frame is start 1's live screen")
      // The guest's batches arrive; the live tree swaps in at ready.
      feed(feed, batches)
      runOnUiThread { observer.laidOut() }
      assertTrue("handOff:Ready" in event, "the frame handed off at ready: $event")
      assertNull(wiring.startMode, "one frame per start: the start is over, a screen opened later gets no frame")
      val live2 = captureToImage()
      assertEquals(0, differingPixels(frameImage, live2, "template-a5/frame-vs-live2.png"), "the swap changed no pixel")
      runOnUiThread { feed.close() }
    }
  }

  /**
   * After a rotation or a process death the guest restores the screen the person left: a frame of the launch's first screen must not be
   * drawn over it, and it must not be recorded as the launch's first screen (2.10).
   */
  @Test fun aScreenThePlatformBroughtBackDrawsNoFrameAndRecordsNone() {
    val batches = batchesOf { ItemScreen(itemBindings) }

    /**
     * One start over [store] in a composition with what an earlier one left ([kept]); the live screen draws and gets ready. Returns what the
     * platform keeps of it, saved while it is composed, as an activity's is.
     */
    fun start(store: FrameStore, kept: Map<String, List<Any?>>?): Map<String, List<Any?>> {
      val saved = SaveableStateRegistry(kept) { true }
      var keeps = emptyMap<String, List<Any?>>()
      runSkikoComposeUiTest(size = Size(SLOT_WIDTH.toFloat(), SLOT_HEIGHT.toFloat()), density = Density(1f)) {
        mainClock.autoAdvance = false
        event.clear()
        val feed = LiveFeed()
        val observer = startHost(wiringOver(store, FrameStartMode.CacheFirst), feed, saved)
        feed(feed, batches)
        runOnUiThread { observer.laidOut() }
        runOnUiThread { keeps = saved.performSave() }
        runOnUiThread { feed.close() }
      }
      return keeps
    }

    val store = newStore()
    val kept = start(store, null)
    assertTrue(event.any { it.startsWith("written:") }, "a launch's first screen is recorded: $event")
    start(store, kept)
    assertFalse("hit" in event || "shown" in event, "the stored frame is not drawn: $event")

    val empty = newStore()
    start(empty, kept)
    assertFalse(event.any { it.startsWith("written:") }, "nothing is recorded: $event")
    assertNull(readStored(empty))
  }

  @Test fun theFirstScreenWithNoFrameEndsTheStartsChanceOfOne() {
    val store = newStore()
    runSkikoComposeUiTest(size = Size(SLOT_WIDTH.toFloat(), SLOT_HEIGHT.toFloat()), density = Density(1f)) {
      mainClock.autoAdvance = false
      val feed = LiveFeed()
      val wiring = wiringOver(store, FrameStartMode.CacheFirst)
      startHost(wiring, feed)
      assertTrue(event.any { it.startsWith("miss:") }, "no frame stored: $event")
      assertNull(wiring.startMode, "one frame per start: this was the start's screen")
      runOnUiThread { feed.close() }
    }
  }

  @Test fun theRecorderFollowsTheRouteWhenItChanges() {
    val store = newStore()
    val batches = batchesOf { ItemScreen(itemBindings) }
    runSkikoComposeUiTest(size = Size(SLOT_WIDTH.toFloat(), SLOT_HEIGHT.toFloat()), density = Density(1f)) {
      mainClock.autoAdvance = false
      val feed = LiveFeed()
      feed.widgetSystem = lineWidgetSystem(ImageLoader.Builder(PlatformContext.INSTANCE).build())
      val wiring = wiringOver(store, FrameStartMode.CacheFirst)
      var route by mutableStateOf<String?>("r1")
      var observer: FrameObserver? = null
      var tap: FrameTap? = null
      setContent {
        CorpusTheme {
          Box(Modifier.size(SLOT_WIDTH.dp, SLOT_HEIGHT.dp)) {
            CachedFirstFrame(wiring, feed.widgetSystem!!, Modifier.size(SLOT_WIDTH.dp, SLOT_HEIGHT.dp), route = route) { _, o, t ->
              observer = o
              tap = t
              val listening = FrameListening { !o.finished }
              CompositionLocalProvider(LocalFrameListening provides listening) { feed.children.Render() }
            }
          }
        }
      }
      settle()
      // The deep link is re-delivered: the view's route is now r2, and the screen that draws is r2's.
      runOnUiThread { route = "r2" }
      settle()
      runOnUiThread { feed.attach(checkNotNull(tap)) }
      feed(feed, batches)
      runOnUiThread { checkNotNull(observer).laidOut() }
      runOnUiThread { feed.close() }
    }
    fun stored(route: String) = (store.read("app", FrameKey(release, "engine", "1", "schema", route, "configuration", "variant")) as? FrameRead.Hit)?.frame
    assertNotNull(stored("r2"), "the frame is filed under the route that drew it")
    assertNull(stored("r1"), "not under the route the view started with")
  }

  @Test fun theInventoryListWithItsSearchFieldIsRecorded() {
    val store = newStore()
    val batches = batchesOf { InventoryScreen(inventoryBindings) }
    recordStart(store, batches)
    // Since MS4-36 slice 2c a text field replays empty (NF5's decision 14), so the search field no longer blocks the frame.
    assertFalse(event.any { it.startsWith("skipped:") }, "the inventory list: $event")
    assertTrue(event.any { it.startsWith("written:") }, "the inventory list wrote its frame: $event")
    assertNotNull(readStored(store), "the inventory list's frame was stored")
  }

  /** The screen the CI row `nf5_cached` starts the reference app at (logic/StockSummary.kt, compiled here as written): Text, Column, Spacer only. */
  @Test fun theStockSummaryTheCiRowStartsAtIsRecorded() {
    val store = newStore()
    recordStart(store, batchesOf { inventory.logic.StockSummary(total = 2, low = 1, names = listOf("Hex bolt M8", "Washer M8")) })
    assertFalse(event.any { it.startsWith("skipped:") }, "the stock summary: $event")
    assertTrue(event.any { it.startsWith("written:") }, "the stock summary wrote its frame: $event")
    assertNotNull(readStored(store), "the stock summary's frame was stored")
  }

  @Test fun aScreenTheRecorderRefusesRecordsNothingAndDrawsLive() {
    val store = newStore()
    // A host that animates content gets the real Crossfade widget, which the recorder never replays (frame-gate.expected.txt).
    val batches = batchesOf(setOf(KeliverHostFeatures.CACHED_FRAME_1, KeliverHostFeatures.ANIMATED_CONTENT_1)) {
      Crossfade(targetState = 1) { GuestBox(GuestModifier.guestFillMaxSize()) {} }
    }
    recordStart(store, batches)
    val skipped = event.filter { it.startsWith("skipped:") }
    assertTrue(skipped.singleOrNull()?.startsWith("skipped:notReplayable") == true, "a Crossfade screen: $event")
    assertNull(readStored(store), "nothing was stored")
  }

  /** Start 2 under [mode]; [body] runs with the hand-off's frame state. Returns nothing: the checks are in [body]. */
  private fun secondStart(mode: FrameStartMode, lookup: FrameLookup, body: SkikoComposeUiTest.(CachedFrameWiring, androidx.compose.ui.graphics.ImageBitmap) -> Unit) {
    val store = newStore()
    val batches = batchesOf { ItemScreen(itemBindings) }
    val live1 = recordStart(store, batches)!!
    event.clear()
    runSkikoComposeUiTest(size = Size(SLOT_WIDTH.toFloat(), SLOT_HEIGHT.toFloat()), density = Density(1f)) {
      mainClock.autoAdvance = false
      val feed = LiveFeed()
      val wiring = wiringOver(store, mode, lookup)
      startHost(wiring, feed)
      try {
        body(wiring, live1)
      } finally {
        runOnUiThread { feed.close() }
      }
    }
  }

  @Test fun underParallelTheFrameDrawsAtOnceAndGoesWhenTheLookupNamesAnotherRelease() = secondStart(FrameStartMode.Parallel, FrameLookup.Pending) { wiring, live1 ->
    assertEquals(0, differingPixels(live1, captureToImage(), "template-a5/parallel-frame.png"), "parallel draws the frame at once (option (c))")
    runOnUiThread { wiring.lookup = FrameLookup.Named("another-manifest-sha") }
    mainClock.advanceTimeByFrame()
    mainClock.advanceTimeByFrame()
    // LOAD_NAMED: the frame went in the frame the step arrived, and nothing of the other release was drawn (the live tree has no content yet).
    assertTrue("handOff:ReleaseMismatch" in event, "the frame dropped on LOAD_NAMED: $event")
    assertTrue(differingPixels(live1, captureToImage(), "template-a5/parallel-after-named.png") != 0, "the frame is gone")
  }

  @Test fun underParallelAConfirmedLookupLeavesTheFrameUp() = secondStart(FrameStartMode.Parallel, FrameLookup.Pending) { wiring, live1 ->
    runOnUiThread { wiring.lookup = FrameLookup.Confirmed }
    settle()
    assertFalse(event.any { it.startsWith("handOff:") }, "SHOW_CACHED keeps the frame: $event")
    assertEquals(0, differingPixels(live1, captureToImage(), "template-a5/parallel-confirmed.png"))
  }

  @Test fun underNetworkFirstTheFrameDrawsOnlyAfterTheLookupNamesItsOwnManifest() = secondStart(FrameStartMode.NetworkFirst, FrameLookup.Pending) { wiring, live1 ->
    assertTrue(differingPixels(live1, captureToImage(), "template-a5/nf-before.png") != 0, "no frame before the lookup")
    runOnUiThread { wiring.lookup = FrameLookup.Named("another-manifest-sha") }
    settle()
    assertTrue(differingPixels(live1, captureToImage(), "template-a5/nf-other.png") != 0, "a lookup that names another manifest never shows the frame")
    runOnUiThread { wiring.lookup = FrameLookup.Named("manifest-sha") }
    settle()
    assertEquals(0, differingPixels(live1, captureToImage(), "template-a5/nf-own.png"), "the lookup named the frame's own manifest")
  }

  @Test fun aCodeLoadThatLoadedAnotherReleaseDropsTheFrame() = secondStart(FrameStartMode.CacheFirst, FrameLookup.Pending) { wiring, live1 ->
    assertEquals(0, differingPixels(live1, captureToImage(), "template-a5/cf-frame.png"))
    runOnUiThread { wiring.loadedRelease = FrameRelease(8, "newer-manifest", "newer-modules") }
    mainClock.advanceTimeByFrame()
    mainClock.advanceTimeByFrame()
    assertTrue("handOff:ReleaseMismatch" in event, "codeLoadSuccess named another release: $event")
  }

  @Test fun withNoStartModeTheLiveContentDrawsAloneAndStillRecords() {
    val store = newStore()
    val batches = batchesOf { ItemScreen(itemBindings) }
    val live1 = recordStart(store, batches)!!
    assertNotNull(readStored(store))
    event.clear()
    runSkikoComposeUiTest(size = Size(SLOT_WIDTH.toFloat(), SLOT_HEIGHT.toFloat()), density = Density(1f)) {
      mainClock.autoAdvance = false
      val feed = LiveFeed()
      // A frame is stored, but the host has not set this start's mode: the table cannot allow it, so there is no hand-off to hide the live content.
      val observer = startHost(wiringOver(store, null), feed)
      // Live content alone: its first batches show at once (no hand-off to wait for), and it records.
      feed(feed, batches)
      runOnUiThread { observer.laidOut() }
      assertFalse(event.any { it.startsWith("handOff:") }, "no hand-off was started: $event")
      assertEquals(0, differingPixels(live1, captureToImage(), "template-a5/null-mode-live.png"), "the live content is on screen and equals the first start's")
      assertTrue(event.any { it.startsWith("written:") }, "the next frame is still recorded: $event")
      runOnUiThread { feed.close() }
    }
  }

  @Test fun noFrameIsRecordedUntilTheLoadedReleaseIsKnownAndItIsFiledUnderIt() {
    val batches = batchesOf { ItemScreen(itemBindings) }
    // codeLoadSuccess has not said which release is running: the frame is not filed under the cached one.
    val unknown = newStore()
    recordStart(unknown, batches, loaded = null)
    assertFalse(event.any { it.startsWith("written:") }, "nothing was written: $event")
    assertNull(readStored(unknown), "nothing stored under the cached release")
    // A newer release loaded: the frame is that release's, never the cached (older) one's.
    event.clear()
    val newer = FrameRelease(8, "newer-manifest", "newer-modules")
    val store = newStore()
    recordStart(store, batches, loaded = newer)
    assertNotNull(readStored(store, newer), "filed under the release that drew it")
    assertNull(readStored(store, release), "not under the older cached release")
  }

  @Test fun theStartTableIsOneFunctionOverModeLookupAndIdentity() {
    val other = FrameRelease(8, "m2", "d2")
    val named = FrameLookup.Named("manifest-sha")
    val otherNamed = FrameLookup.Named("m2")
    // cache-first: the identity alone.
    for (lookup in listOf(FrameLookup.Pending, FrameLookup.Confirmed, FrameLookup.Failed, otherNamed)) {
      assertTrue(frameMayShow(FrameStartMode.CacheFirst, lookup, release, release), "cache-first, $lookup")
      assertFalse(frameMayShow(FrameStartMode.CacheFirst, lookup, release, other), "cache-first, another cached release, $lookup")
      assertFalse(frameMayShow(FrameStartMode.CacheFirst, lookup, release, null), "no recorded identity is no frame, $lookup")
    }
    // parallel (option (c)): at once, and never once the lookup names another release.
    assertTrue(frameMayShow(FrameStartMode.Parallel, FrameLookup.Pending, release, release))
    assertTrue(frameMayShow(FrameStartMode.Parallel, FrameLookup.Confirmed, release, release))
    assertTrue(frameMayShow(FrameStartMode.Parallel, FrameLookup.Failed, release, release))
    assertFalse(frameMayShow(FrameStartMode.Parallel, otherNamed, release, release))
    assertFalse(frameMayShow(FrameStartMode.Parallel, FrameLookup.Pending, release, other))
    // network-first: only after the lookup names the frame's own manifest.
    assertFalse(frameMayShow(FrameStartMode.NetworkFirst, FrameLookup.Pending, release, release))
    assertFalse(frameMayShow(FrameStartMode.NetworkFirst, FrameLookup.Confirmed, release, release))
    assertFalse(frameMayShow(FrameStartMode.NetworkFirst, FrameLookup.Failed, release, release))
    assertFalse(frameMayShow(FrameStartMode.NetworkFirst, otherNamed, release, release))
    assertTrue(frameMayShow(FrameStartMode.NetworkFirst, named, release, release))
  }

  @Test fun theOffSwitchIsOffAndTheSessionFailsClosed() {
    // As shipped: off, and no `keliver.cachedFrame@1` declared (so a guest writes no markers).
    assertFalse(HostFeatures.cachedFrames)
    assertFalse("keliver.cachedFrame@1" in HostFeatures.implemented)
    assertEquals(HostFeatures.implemented, HostFeatures.implementedWith(false))
    // On, it is that one name more, and its requirements hold.
    assertEquals(HostFeatures.implemented + "keliver.cachedFrame@1", HostFeatures.implementedWith(true))
    assertEquals(emptyMap(), KeliverHostFeatures.missingRequirements(HostFeatures.implementedWith(true)))
    // A store nobody opened refuses everything (fail closed, 2.9); `accounts = HOST` waits for the app's `session()`.
    val store = newStore()
    // The one wiring, installed once with HOST (the store stays shut until the app says who is signed in).
    val wiring = newWiring(store)
    KeliverCachedFrames.install(wiring, FrameAccounts.HOST)
    assertNull(readStored(store))
    KeliverCachedFrames.session("user-1")
    assertNull(readStored(store), "opened, still nothing stored")
    // A session change deletes frames before it returns: record one under user-1, then log in as another.
    val batches = batchesOf { ItemScreen(itemBindings) }
    runSkikoComposeUiTest(size = Size(SLOT_WIDTH.toFloat(), SLOT_HEIGHT.toFloat()), density = Density(1f)) {
      mainClock.autoAdvance = false
      val feed = LiveFeed()
      val observer = startHost(wiring.primed(FrameStartMode.CacheFirst), feed)
      feed(feed, batches)
      runOnUiThread { observer.laidOut() }
      runOnUiThread { feed.close() }
    }
    assertNotNull(readStored(store), "a frame for user-1")
    KeliverCachedFrames.session("user-2")
    assertNull(readStored(store), "user-2 never sees user-1's frame")
  }

  /**
   * One start whose live content of user "a" reaches its `ready` edge after [change] ran (the session moved on to another account while it
   * loaded, or at the frame's capture). Returns the store: nothing of "a" may be in it under whoever is signed in now.
   */
  private fun recordAcross(change: (SkikoComposeUiTest, CachedFrameWiring) -> Unit, writer: FrameWriteExecutor = FrameWriteExecutor.Inline, after: () -> Unit = {}): FrameStore {
    val store = newStore()
    val wiring = newWiring(store, writer)
    KeliverCachedFrames.install(wiring, FrameAccounts.HOST)
    KeliverCachedFrames.session("a")
    val batches = batchesOf { ItemScreen(itemBindings) }
    runSkikoComposeUiTest(size = Size(SLOT_WIDTH.toFloat(), SLOT_HEIGHT.toFloat()), density = Density(1f)) {
      mainClock.autoAdvance = false
      val feed = LiveFeed()
      val observer = startHost(wiring.primed(FrameStartMode.CacheFirst), feed)
      change(this, wiring)
      feed(feed, batches)
      runOnUiThread { observer.laidOut() }
      after()
      runOnUiThread { feed.close() }
    }
    return store
  }

  @Test fun aSlowFetchUnderAThatBecomesReadyAfterSessionBRecordsNothing() {
    val store = recordAcross({ _, _ -> KeliverCachedFrames.session("b") })
    assertNull(readStored(store), "nothing of a, under b")
    assertTrue(event.none { it.startsWith("written:") }, "$event")
    assertTrue("skipped:sessionChanged" in event, "$event")
  }

  @Test fun aSignOutWhileLoadingRecordsNothingForTheNextSignedOutStart() {
    val store = recordAcross({ _, _ -> KeliverCachedFrames.session(null) })
    assertNull(readStored(store), "nothing of a, signed out")
    assertTrue(event.none { it.startsWith("written:") }, "$event")
  }

  @Test fun aWriteQueuedBeforeSessionBAndRunAfterItWritesNothing() {
    val queued = mutableListOf<() -> Unit>()
    var store: FrameStore? = null
    store = recordAcross({ _, _ -> }, FrameWriteExecutor { queued += it }, after = {
      assertEquals(1, queued.size, "the write waits in the queue")
      KeliverCachedFrames.session("b")
      queued.single()()
    })
    assertNull(readStored(store), "the queued write of a did not run under b")
    assertTrue(event.none { it.startsWith("written:") }, "$event")
  }

  /**
   * A start over a's stored frame in which [change] runs at a step of the composition (from the key's read, or from a word the wiring
   * reports). No `beginStart`, so the session counter is what refuses. Returns a's live pixels and what was drawn.
   */
  private fun startOverAsFrame(
    atKey: () -> Unit = {},
    atEvent: (String) -> Unit = {},
  ): Triple<FrameStore, CachedFrameWiring, Pair<androidx.compose.ui.graphics.ImageBitmap, androidx.compose.ui.graphics.ImageBitmap>> {
    val store = newStore()
    val wiring = newWiring(store)
    KeliverCachedFrames.install(wiring, FrameAccounts.HOST)
    KeliverCachedFrames.session("a")
    val batches = batchesOf { ItemScreen(itemBindings) }
    var live1: androidx.compose.ui.graphics.ImageBitmap? = null
    runSkikoComposeUiTest(size = Size(SLOT_WIDTH.toFloat(), SLOT_HEIGHT.toFloat()), density = Density(1f)) {
      mainClock.autoAdvance = false
      val feed = LiveFeed()
      val observer = startHost(wiring.primed(FrameStartMode.CacheFirst), feed)
      feed(feed, batches)
      runOnUiThread { observer.laidOut() }
      live1 = captureToImage()
      runOnUiThread { feed.close() }
    }
    assertNotNull(readStored(store), "a's frame is stored")
    event.clear()
    wiring.beginStart()
    onKey = atKey
    onEvent = atEvent
    var drawn: androidx.compose.ui.graphics.ImageBitmap? = null
    runSkikoComposeUiTest(size = Size(SLOT_WIDTH.toFloat(), SLOT_HEIGHT.toFloat()), density = Density(1f)) {
      mainClock.autoAdvance = false
      val feed = LiveFeed()
      feed.widgetSystem = lineWidgetSystem(ImageLoader.Builder(PlatformContext.INSTANCE).build())
      wiring.primed(FrameStartMode.CacheFirst)
      var observer: FrameObserver? = null
      setContent {
        CorpusTheme {
          Box(Modifier.size(SLOT_WIDTH.dp, SLOT_HEIGHT.dp)) {
            CachedFirstFrame(wiring, feed.widgetSystem!!, Modifier.size(SLOT_WIDTH.dp, SLOT_HEIGHT.dp)) { _, o, tap ->
              observer = o
              if (!feed.attached) feed.attach(tap)
            }
          }
        }
      }
      drawn = captureToImage()
      feed(feed, batches)
      runOnUiThread { checkNotNull(observer).laidOut() }
      runOnUiThread { feed.close() }
    }
    return Triple(store, wiring, live1!! to drawn!!)
  }

  /** `session("b")` from another thread, the store not yet following (its file work still to come): the read still succeeds for a. */
  private fun sessionBFromAnotherThread() {
    Thread { KeliverCachedFrames.session("b", follow = { _, _ -> }) }.also { it.start() }.join()
  }

  @Test fun sessionFromAnotherThreadDuringTheCompositionRecordsNothingAndDrawsNoFrame() {
    var changed = false
    val (_, _, images) = startOverAsFrame(atKey = {
      if (!changed) {
        changed = true
        sessionBFromAnotherThread()
      }
    })
    assertTrue("userChanged" in event, "the change came during the composition: $event")
    assertTrue(differingPixels(images.first, images.second, "template-a5/key-change.png") != 0, "a's frame was not drawn for b")
    assertTrue(event.none { it.startsWith("written:") }, "$event")
    assertTrue("skipped:sessionChanged" in event, "$event")
  }

  @Test fun theSameUserAgainChangesNothingAndTheFrameIsStillRecorded() {
    val store = recordAcross({ _, _ -> KeliverCachedFrames.session("a") })
    assertNotNull(readStored(store), "the same user again: recorded as before")
    assertTrue(event.any { it.startsWith("written:") }, "$event")
  }

  @Test fun aFrameReadUnderAIsNotKeptWhenSessionBArrivesBeforeTheReadReturns() {
    var changed = false
    val (_, wiring, images) = startOverAsFrame(atEvent = {
      if (it == "hit" && !changed) {
        changed = true
        // After the read: the store follows too.
        Thread { KeliverCachedFrames.session("b") }.also { t -> t.start() }.join()
      }
    })
    assertTrue("userChanged" in event, "$event")
    assertNull(wiring.storedFor(null), "the frame read for a is not kept for b")
    assertTrue(differingPixels(images.first, images.second, "template-a5/read-change.png") != 0, "and not drawn")
  }

  // ---- The rule: the user changed under a running guest, so nothing is saved or shown from a saved frame until the guest starts again ----

  /** A guest started signed in as "a" (the order a host makes: the app's `session`, then `start`'s `beginStart`). */
  private fun startedAsA(store: FrameStore): CachedFrameWiring {
    val wiring = newWiring(store)
    KeliverCachedFrames.install(wiring, FrameAccounts.HOST)
    KeliverCachedFrames.session("a")
    KeliverCachedFrames.beginStart()
    return wiring.primed(FrameStartMode.CacheFirst)
  }

  /** A screen composed now (a new composition, as after a rotation) that reaches its `ready` edge. */
  private fun screenToReady(wiring: CachedFrameWiring, batches: List<List<Change>>) {
    runSkikoComposeUiTest(size = Size(SLOT_WIDTH.toFloat(), SLOT_HEIGHT.toFloat()), density = Density(1f)) {
      mainClock.autoAdvance = false
      val feed = LiveFeed()
      val observer = startHost(wiring, feed)
      feed(feed, batches)
      runOnUiThread { observer.laidOut() }
      runOnUiThread { feed.close() }
    }
  }

  private fun assertNothingWritten(store: FrameStore) {
    assertNull(readStored(store), "nothing stored")
    assertTrue(event.none { it.startsWith("written:") }, "nothing written: $event")
  }

  @Test fun aScreenComposedWhileTheStoreFollowsAChangeRecordsNothing() {
    val store = newStore()
    val wiring = startedAsA(store)
    val batches = batchesOf { ItemScreen(itemBindings) }
    runSkikoComposeUiTest(size = Size(SLOT_WIDTH.toFloat(), SLOT_HEIGHT.toFloat()), density = Density(1f)) {
      mainClock.autoAdvance = false
      val feed = LiveFeed()
      lateinit var observer: FrameObserver
      // The main thread composes a screen of a's while the session call is still doing the store's file work.
      KeliverCachedFrames.session("b", follow = { target, account ->
        observer = startHost(wiring, feed)
        target.session(account)
      })
      feed(feed, batches)
      runOnUiThread { observer.laidOut() }
      runOnUiThread { feed.close() }
    }
    assertNothingWritten(store)
    assertTrue("skipped:sessionChanged" in event, "$event")
  }

  @Test fun aRotationAndANewRouteAfterAChangeRecordNothing() {
    val store = newStore()
    val wiring = startedAsA(store)
    val batches = batchesOf { ItemScreen(itemBindings) }
    KeliverCachedFrames.session("b")
    screenToReady(wiring, batches)
    assertNothingWritten(store)
    runSkikoComposeUiTest(size = Size(SLOT_WIDTH.toFloat(), SLOT_HEIGHT.toFloat()), density = Density(1f)) {
      mainClock.autoAdvance = false
      val feed = LiveFeed()
      feed.widgetSystem = lineWidgetSystem(ImageLoader.Builder(PlatformContext.INSTANCE).build())
      var route by mutableStateOf<String?>("r1")
      var observer: FrameObserver? = null
      var tap: FrameTap? = null
      setContent {
        CorpusTheme {
          Box(Modifier.size(SLOT_WIDTH.dp, SLOT_HEIGHT.dp)) {
            CachedFirstFrame(wiring, feed.widgetSystem!!, Modifier.size(SLOT_WIDTH.dp, SLOT_HEIGHT.dp), route = route) { _, o, t ->
              observer = o
              tap = t
              val listening = FrameListening { !o.finished }
              CompositionLocalProvider(LocalFrameListening provides listening) { feed.children.Render() }
            }
          }
        }
      }
      settle()
      runOnUiThread { route = "r2" }
      settle()
      runOnUiThread { feed.attach(checkNotNull(tap)) }
      feed(feed, batches)
      runOnUiThread { checkNotNull(observer).laidOut() }
      runOnUiThread { feed.close() }
    }
    for (route in listOf("r1", "r2")) {
      assertNull((store.read("app", FrameKey(release, "engine", "1", "schema", route, "configuration", "variant")) as? FrameRead.Hit)?.frame, route)
    }
    assertNothingWritten(store)
  }

  @Test fun aStoreThatFailsToFollowAChangeGivesNoFrameAndRecordsNothing() {
    val store = newStore()
    val wiring = startedAsA(store)
    val batches = batchesOf { ItemScreen(itemBindings) }
    screenToReady(wiring, batches)
    assertNotNull(readStored(store), "a's frame")
    event.clear()
    // The store stays on a's session: the flag alone keeps a's frame off b's screens, and b's screens out of a's files.
    KeliverCachedFrames.session("b", follow = { _, _ -> error("the store cannot follow") })
    assertNull(wiring.storedFor(null), "a's frame is not read for b")
    assertNull(wiring.storedFor("another"))
    screenToReady(wiring, batches)
    assertTrue(event.none { it.startsWith("written:") }, "$event")
    assertTrue("skipped:sessionChanged" in event, "$event")
  }

  @Test fun aNewGuestRecordsAgainUnderTheNewUserOnly() {
    val store = newStore()
    val wiring = startedAsA(store)
    val batches = batchesOf { ItemScreen(itemBindings) }
    KeliverCachedFrames.session("b")
    screenToReady(wiring, batches)
    assertNothingWritten(store)
    event.clear()
    KeliverCachedFrames.beginStart()
    screenToReady(wiring.primed(FrameStartMode.CacheFirst), batches)
    assertNotNull(readStored(store), "the new guest's screen is saved: $event")
    KeliverCachedFrames.session("a")
    assertNull(readStored(store), "it was b's")
  }

  @Test fun theSameUserAgainAfterTheGuestStartedChangesNothing() {
    val store = newStore()
    val wiring = startedAsA(store)
    KeliverCachedFrames.session("a")
    screenToReady(wiring, batchesOf { ItemScreen(itemBindings) })
    assertNotNull(readStored(store), "$event")
  }

  @Test fun aFirstSessionCallAfterTheGuestStartedIsAChange() {
    val store = newStore()
    val wiring = newWiring(store)
    KeliverCachedFrames.install(wiring, FrameAccounts.HOST)
    KeliverCachedFrames.beginStart()
    // Nothing said whose the running guest is: its screens are saved for nobody.
    KeliverCachedFrames.session("a")
    screenToReady(wiring.primed(FrameStartMode.CacheFirst), batchesOf { ItemScreen(itemBindings) })
    assertNothingWritten(store)
  }

  /**
   * A start whose frame is committed, and then the user changes before the draw of that frame (`shown` is reported from a `SideEffect`:
   * after the composition is applied, before the draw). The next recomposition takes the frame down; this is the pass before it. [host]
   * is the loading screen or the running screen.
   */
  private fun drawnAfterAChangeBeforeTheDraw(name: String, host: @androidx.compose.runtime.Composable (CachedFrameWiring, dev.keliver.widget.WidgetSystem<@androidx.compose.runtime.Composable (Modifier) -> Unit>) -> Unit) {
    val store = newStore()
    val wiring = startedAsA(store)
    val batches = batchesOf { ItemScreen(itemBindings) }
    var live1: androidx.compose.ui.graphics.ImageBitmap? = null
    runSkikoComposeUiTest(size = Size(SLOT_WIDTH.toFloat(), SLOT_HEIGHT.toFloat()), density = Density(1f)) {
      mainClock.autoAdvance = false
      val feed = LiveFeed()
      val observer = startHost(wiring, feed)
      feed(feed, batches)
      runOnUiThread { observer.laidOut() }
      live1 = captureToImage()
      runOnUiThread { feed.close() }
    }
    assertNotNull(readStored(store), "a's frame is stored")
    KeliverCachedFrames.beginStart()
    wiring.primed(FrameStartMode.Parallel)
    event.clear()
    onEvent = { if (it == "shown") KeliverCachedFrames.session("b") }
    runSkikoComposeUiTest(size = Size(SLOT_WIDTH.toFloat(), SLOT_HEIGHT.toFloat()), density = Density(1f)) {
      mainClock.autoAdvance = false
      val system = lineWidgetSystem(ImageLoader.Builder(PlatformContext.INSTANCE).build())
      setContent { CorpusTheme { Box(Modifier.size(SLOT_WIDTH.dp, SLOT_HEIGHT.dp)) { host(wiring, system) } } }
      val drawn = captureToImage()
      assertTrue("shown" in event && "userChanged" in event, "the change came after the composition: $event")
      assertTrue(differingPixels(live1!!, drawn, "template-a5/$name.png") != 0, "a's frame was not drawn for b")
    }
  }

  @Test fun aChangeBetweenTheCompositionAndTheDrawDrawsNoFrameOnTheLoadingScreen() =
    drawnAfterAChangeBeforeTheDraw("draw-loading") { wiring, system -> LoadingFrameOf(wiring, system, null) { Box(Modifier.fillMaxSize()) } }

  @Test fun aChangeBetweenTheCompositionAndTheDrawDrawsNoFrameOnTheRunningScreen() =
    drawnAfterAChangeBeforeTheDraw("draw-running") { wiring, system -> CachedFirstFrame(wiring, system, Modifier.fillMaxSize()) { _, _, _ -> Box(Modifier.fillMaxSize()) } }

  /** The stored frame's widgets are drawn inside Keliver's `LocalUriHandler`, as the live content's are (design §45.8). */
  @Test fun theCachedFramesWidgetsGetKeliversLinkHandler() {
    val store = newStore()
    recordStart(store, batchesOf { ItemScreen(itemBindings) })!!
    nowMs = 0
    val seen = mutableListOf<androidx.compose.ui.platform.UriHandler>()
    val core = ComposeUiKeliverComposeCoreWidgetFactory()
    val system = dev.keliver.compose.root.widget.KeliverComposeWidgetSystem(
      KeliverCompose = object : dev.keliver.compose.root.widget.KeliverComposeWidgetFactory<@Composable (Modifier) -> Unit> {},
      KeliverComposeCore = object : dev.keliver.compose.core.widget.KeliverComposeCoreWidgetFactory<@Composable (Modifier) -> Unit> by core {
        override fun GenText1(): dev.keliver.compose.core.widget.GenText1<@Composable (Modifier) -> Unit> {
          val real = core.GenText1()
          return object : dev.keliver.compose.core.widget.GenText1<@Composable (Modifier) -> Unit> by real {
            override val value: @Composable (Modifier) -> Unit = { modifier ->
              seen += androidx.compose.ui.platform.LocalUriHandler.current
              real.value(modifier)
            }
          }
        }
      },
      KeliverComposeCoil = dev.keliver.compose.coil.composeui.ComposeUiKeliverComposeCoilWidgetFactory(),
      KeliverComposeMaterial3Pickers = null,
      KeliverComposeMaterial3Overlays = null,
      absentWidget = { error("the item screen has no absent widget") },
    )
    runSkikoComposeUiTest(size = Size(SLOT_WIDTH.toFloat(), SLOT_HEIGHT.toFloat()), density = Density(1f)) {
      mainClock.autoAdvance = false
      val wiring = wiringOver(store, FrameStartMode.Parallel, FrameLookup.Pending, loaded = null)
      setContent { CorpusTheme { LoadingFrameOf(wiring, system, null) { Box(Modifier.fillMaxSize()) } } }
      settle()
      assertTrue(seen.isNotEmpty(), "the frame drew its texts: $event")
      assertTrue(seen.all { it is hosttemplate.KeliverUriHandler }, "${seen.map { it::class.qualifiedName }.toSet()}")
    }
  }

  @Test fun sessionDropsThePrefetchedResponsesOnItsFirstCallAndOnEveryChange() {
    KeliverCachedFrames.uninstall()
    // No wiring, no store (the switch is off): nothing is touched, and the answer is still right.
    assertTrue(KeliverCachedFrames.session("a"), "the first call of a process: a response fetched before it may be another user's")
    assertFalse(KeliverCachedFrames.session("a"), "the same user again drops nothing")
    assertTrue(KeliverCachedFrames.session("b"), "a change of user")
    assertTrue(KeliverCachedFrames.session(null), "a sign-out")
    assertFalse(KeliverCachedFrames.session(null))
    KeliverCachedFrames.uninstall()
    assertTrue(KeliverCachedFrames.session("b"), "a new process starts again")
  }

  @Test fun aChangeOfUserClearsTheFramesInMemoryAndTheModeAndAFrameOnScreenGoesAtOnce() = loadingStart(FrameStartMode.Parallel) { wiring, live1 ->
    assertEquals(0, differingPixels(live1, captureToImage(), "template-a5/user-before.png"), "the frame is up")
    assertNotNull(wiring.storedFor(null), "the frame was read into memory")
    runOnUiThread { KeliverCachedFrames.session("user-1") }
    settle()
    assertEquals(FrameStartMode.Parallel, wiring.startMode, "the first call only says who is signed in")
    runOnUiThread { KeliverCachedFrames.session("user-2") }
    settle()
    assertNull(wiring.startMode, "no frame for the rest of this start")
    assertTrue("userChanged" in event, "$event")
    onNodeWithTag("fallback").assertExists()
    // A screen created later in the process (rotation, opening it again) finds no frame of the other user in memory: it reads the store, which is empty.
    assertNull(wiring.storedFor(null), "the in-memory frames went with the change")
  }

  @Test fun aFrameOnScreenGoesBeforeTheStoreHasFollowedTheChange() = loadingStart(FrameStartMode.Parallel) { wiring, live1 ->
    runOnUiThread { KeliverCachedFrames.session("user-1") }
    settle()
    assertEquals(0, differingPixels(live1, captureToImage(), "template-a5/user-follow-before.png"), "the frame is up")
    // `session` swallows what `follow` throws, so what is seen there is asserted after it.
    var whileFollowing: androidx.compose.ui.graphics.ImageBitmap? = null
    KeliverCachedFrames.session("user-2", follow = { target, account ->
      settle()
      whileFollowing = captureToImage()
      target.session(account)
    })
    assertTrue(differingPixels(live1, whileFollowing!!, "template-a5/user-follow-held.png") != 0, "a's frame was still drawn while the store followed")
  }

  @Test fun aChangeOfUserTakesTheRunningScreensFrameDownAtOnce() = secondStart(FrameStartMode.CacheFirst, FrameLookup.Pending) { wiring, live1 ->
    assertEquals(0, differingPixels(live1, captureToImage(), "template-a5/user-run-before.png"))
    runOnUiThread { KeliverCachedFrames.session("user-1") }
    runOnUiThread { KeliverCachedFrames.session("user-2") }
    settle()
    assertTrue("handOff:Discarded" in event, "the frame went at once: $event")
  }

  // ---- The host's hooks (A5's remainder): the start table's inputs, the loading screen's frame, and a failure at any step ----

  @Test fun theStartTableIsFedByTheStartsChoiceAndCrashRollbackNeverShowsAFrame() {
    val wiring = newWiring(newStore())
    wiring.startChosen("parallel", crashRollback = false)
    assertEquals(FrameStartMode.Parallel, wiring.startMode)
    wiring.startChosen("cache-first", crashRollback = false)
    assertEquals(FrameStartMode.CacheFirst, wiring.startMode)
    wiring.startChosen("network-first", crashRollback = false)
    assertEquals(FrameStartMode.NetworkFirst, wiring.startMode)
    // Crash rollback has a say in this start (whatever mode it chose): never a frame.
    for (wire in listOf("parallel", "cache-first", "network-first")) {
      wiring.startChosen(wire, crashRollback = true)
      assertNull(wiring.startMode, "rollback, $wire")
    }
    // A name the table does not know is no frame, never a guess.
    wiring.startChosen("sideways", crashRollback = false)
    assertNull(wiring.startMode)
    // A new start forgets the last one's mode, lookup, release and stop.
    wiring.startChosen("parallel", crashRollback = false)
    wiring.lookupNamed("m2")
    wiring.codeLoaded(7, "manifest-sha", "module-digest")
    wiring.loadFailed()
    wiring.beginStart()
    assertNull(wiring.startMode)
    assertEquals(FrameLookup.Pending, wiring.lookup)
    assertNull(wiring.loadedRelease)
    assertFalse(wiring.stopped)
  }

  @Test fun theLookupAndTheLoadedReleaseAreRecordedAsTheHostSawThem() {
    val wiring = newWiring(newStore())
    wiring.lookupConfirmed()
    assertEquals(FrameLookup.Confirmed, wiring.lookup)
    wiring.lookupFailed()
    assertEquals(FrameLookup.Failed, wiring.lookup)
    wiring.lookupNamed("m2")
    assertEquals(FrameLookup.Named("m2"), wiring.lookup)
    // The index named no sha256: it names a release that can match no frame.
    wiring.lookupNamed(null)
    assertEquals(FrameLookup.Named(""), wiring.lookup)
    assertFalse(frameMayShow(FrameStartMode.NetworkFirst, wiring.lookup, release, release))
    wiring.codeLoaded(7, "manifest-sha", "module-digest")
    assertEquals(release, wiring.loadedRelease)
    wiring.codeLoaded(null, "manifest-sha", "module-digest")
    assertEquals(FrameRelease(0, "manifest-sha", "module-digest"), wiring.loadedRelease, "a manifest with no sequence is 0, as the cached release's record says")
    // No sha256 of the manifest Zipline served: no identity, so nothing is recorded or compared.
    wiring.codeLoaded(7, null, "module-digest")
    assertNull(wiring.loadedRelease)
  }

  @Test fun aLoadFromTheCacheIsFiledUnderTheRecordsShaWithTheManifestsOwnSequenceAndDigest() {
    val wiring = newWiring(newStore()) // its cachedRelease is `release` (7, manifest-sha, module-digest)
    wiring.codeLoadedFromCache(7, "module-digest")
    assertEquals(release, wiring.loadedRelease, "the cache loaded what the record says: the frame stays")
    // The record says one release and the cache really held another: the identities differ, so the frame goes (2.8).
    wiring.codeLoadedFromCache(8, "other-digest")
    assertEquals(FrameRelease(8, "manifest-sha", "other-digest"), wiring.loadedRelease)
    assertTrue(wiring.loadedRelease != release)
    // No record, no identity.
    val noRecord = CachedFrameWiring(newStore(), "app", { FrameKey(it, "e", "1", "s", "r", "c", "v") }, { null }, writer = FrameWriteExecutor.Inline)
    noRecord.codeLoadedFromCache(7, "module-digest")
    assertNull(noRecord.loadedRelease)
  }

  @Test fun theRecordedReleaseNeedsAShaAndADigest() {
    assertEquals(FrameRelease(7, "sha", "digest"), recordedFrameRelease("sha", 7, "digest"))
    assertEquals(FrameRelease(0, "sha", "digest"), recordedFrameRelease("sha", null, "digest"))
    assertNull(recordedFrameRelease(null, 7, "digest"))
    assertNull(recordedFrameRelease("sha", 7, null))
    assertNull(recordedFrameRelease("", 7, "digest"))
  }

  @Test fun theHostInstallsTheWiringOnceAndOnlyWhenTheSwitchIsOn() {
    val store = newStore()
    KeliverCachedFrames.uninstall()
    val before = KeliverCachedFrames.installed
    installCachedFrames(store, "app", "engine", { "config" }, { release }, { true }, { event += it }, enabled = false)
    assertEquals(before, KeliverCachedFrames.installed, "switched off: nothing installed")
    installCachedFrames(null, "app", "engine", { "config" }, { release }, { true }, { event += it }, enabled = true)
    assertEquals(before, KeliverCachedFrames.installed, "no store could be made: nothing installed")
    // The store stays shut until the app says who is signed in (HOST, the default): fail closed.
    installCachedFrames(store, "app", "engine", { "config" }, { release }, { true }, { event += it }, enabled = true)
    val installed = assertNotNull(KeliverCachedFrames.installed)
    assertNull(installed.store.read("app", installed.keyFor(release)).let { (it as? FrameRead.Hit)?.frame })
    // The key carries the engine, the line's widget version, the schema hash and the device's configuration (dark mode among it).
    val key = installed.keyFor(release)
    assertEquals(listOf("engine", "0.5.0", hosttemplate.LINE_SCHEMA_HASH, "config"), listOf(key.engine, key.widgetVersion, key.schemaHash, key.configuration))
    assertTrue(key.schemaHash.length == 64, key.schemaHash)
    // A second call changes nothing (one wiring per process).
    installCachedFrames(newStore(), "other", "engine", { "config" }, { release }, { true }, { event += it }, enabled = true)
    assertTrue(KeliverCachedFrames.installed === installed)
  }

  /** The loading screen of a start: the template's [LoadingFrameOf] over a red fallback (today's loading screen), in its own composition. */
  private fun SkikoComposeUiTest.startLoading(wiring: CachedFrameWiring?) {
    val system = lineWidgetSystem(ImageLoader.Builder(PlatformContext.INSTANCE).build())
    setContent {
      CorpusTheme {
        Box(Modifier.size(SLOT_WIDTH.dp, SLOT_HEIGHT.dp).testTag("slot")) {
          LoadingFrameOf(wiring, system, null) { Box(Modifier.fillMaxSize().background(Color.Red).testTag("fallback")) }
        }
      }
    }
    settle()
  }

  /** Start 1 stored the item screen's frame; [body] runs on start 2's loading screen under [mode] and [lookup] (start 1's live pixels as the argument). */
  private fun loadingStart(
    mode: FrameStartMode?,
    lookup: FrameLookup = FrameLookup.Pending,
    prepare: (CachedFrameWiring) -> Unit = {},
    body: SkikoComposeUiTest.(CachedFrameWiring, androidx.compose.ui.graphics.ImageBitmap) -> Unit,
  ) {
    val store = newStore()
    val live1 = recordStart(store, batchesOf { ItemScreen(itemBindings) })!!
    event.clear()
    nowMs = 0
    runSkikoComposeUiTest(size = Size(SLOT_WIDTH.toFloat(), SLOT_HEIGHT.toFloat()), density = Density(1f)) {
      mainClock.autoAdvance = false
      val wiring = wiringOver(store, mode, lookup, loaded = null).also(prepare)
      startLoading(wiring)
      body(wiring, live1)
    }
  }

  @Test fun underParallelTheLoadingScreenDrawsTheFrameBeforeTheHostRunsAndNoInputReachesIt() =
    loadingStart(FrameStartMode.Parallel) { wiring, live1 ->
      assertTrue("hit" in event, "the loading screen read the stored frame: $event")
      assertEquals(0, differingPixels(live1, captureToImage(), "template-a5/loading-frame.png"), "the frame is start 1's live screen, drawn with no running app")
      // A dead frame: its buttons are not in the semantics tree, the fallback beneath it is not reachable, and a touch changes nothing.
      onAllNodes(hasClickAction()).assertCountEquals(0)
      onNodeWithTag("fallback").assertDoesNotExist()
      onNodeWithTag("slot").performTouchInput { click(center) }
      // (A touch advances the test clock, and the frame's progress indicator animates with time: pixels after it are not compared; the
      // overlay's own consumption of pointer events is FrameHandOffInputTest's and CachedFrameContentTest's.)
      onAllNodes(hasClickAction()).assertCountEquals(0)
      onNodeWithTag("fallback").assertDoesNotExist()
      assertFalse(event.any { it.startsWith("loadingHandOff:") }, "the frame is still up: $event")
      // The lookup confirms the cached release: the frame stays (the host then shows the running app, drawing it in CachedFirstFrame).
      runOnUiThread { wiring.lookupConfirmed() }
      settle()
      onNodeWithTag("fallback").assertDoesNotExist()
      assertFalse(event.any { it.startsWith("loadingHandOff:") }, "a confirmed lookup keeps the frame: $event")
    }

  @Test fun theLoadingFrameGoesWhenTheLookupNamesAnotherRelease() = loadingStart(FrameStartMode.Parallel) { wiring, live1 ->
    runOnUiThread { wiring.lookupNamed("another-manifest-sha") }
    settle()
    assertTrue(differingPixels(live1, captureToImage(), "template-a5/loading-named.png") != 0, "the frame is gone")
    onNodeWithTag("fallback").assertExists()
  }

  @Test fun theLoadingFrameLeavesAtItsLimit() = loadingStart(FrameStartMode.Parallel) { wiring, live1 ->
    nowMs = 5_000
    mainClock.advanceTimeBy(6_000)
    settle()
    assertTrue("loadingHandOff:FrameTimeout" in event, "the frame's limit ran out while the lookup waited: $event")
    assertTrue(wiring.endedWhileLoading, "the running screen draws no second frame")
    assertTrue(differingPixels(live1, captureToImage(), "template-a5/loading-timeout.png") != 0, "today's loading screen shows")
    onNodeWithTag("fallback").assertExists()
  }

  @Test fun theFramesFirstDrawIsStampedOnceAndTheLimitCountsFromIt() = loadingStart(FrameStartMode.Parallel) { wiring, _ ->
    assertEquals(0L, wiring.frameShownMillis, "the loading screen drew the frame at 0 ms")
    assertEquals(5_000L, wiring.frameLimitLeftMillis())
    assertEquals(dev.keliver.treehouse.composeui.FrameHandOff({ 0L }).frameLimitMillis, hosttemplate.LINE_FRAME_LIMIT_MILLIS, "the template's limit is the library's")
    nowMs = 2_000
    assertEquals(3_000L, wiring.frameLimitLeftMillis(), "2 s of the one limit are gone")
    runOnUiThread { wiring.frameShown() }
    assertEquals(0L, wiring.frameShownMillis, "a later draw does not move the first one")
    nowMs = 9_000
    assertEquals(0L, wiring.frameLimitLeftMillis())
  }

  @Test fun theOneLimitRunsFromTheFirstDrawAcrossTheLoadingAndTheRunningScreen() {
    val store = newStore()
    recordStart(store, batchesOf { ItemScreen(itemBindings) })
    event.clear()
    nowMs = 0
    runSkikoComposeUiTest(size = Size(SLOT_WIDTH.toFloat(), SLOT_HEIGHT.toFloat()), density = Density(1f)) {
      mainClock.autoAdvance = false
      val wiring = wiringOver(store, FrameStartMode.Parallel, loaded = release)
      val system = lineWidgetSystem(ImageLoader.Builder(PlatformContext.INSTANCE).build())
      var running by mutableStateOf(false)
      setContent {
        CorpusTheme {
          Box(Modifier.size(SLOT_WIDTH.dp, SLOT_HEIGHT.dp)) {
            // The host's own switch: one pass flips Loading to Running (the loading screen leaves, the running screen composes).
            if (!running) {
              LoadingFrameOf(wiring, system, null) { Box(Modifier.fillMaxSize().background(Color.Red)) }
            } else {
              CachedFirstFrame(wiring, system, Modifier.fillMaxSize()) { _, _, _ -> Box(Modifier.fillMaxSize().testTag("live")) }
            }
          }
        }
      }
      settle()
      assertEquals(0L, wiring.frameShownMillis)
      nowMs = 3_000
      runOnUiThread { running = true }
      settle()
      assertFalse(event.any { it.startsWith("loadingHandOff:") || it.startsWith("handOff:") }, "the frame is still up after the switch: $event")
      onAllNodesWithContentDescription(hosttemplate.LOADING_LABEL).assertCountEquals(1) // the running screen's frame: one node too
      nowMs = 4_900
      mainClock.advanceTimeBy(6_000)
      assertFalse(event.any { it.startsWith("handOff:") }, "4.9 s after the first draw: still up: $event")
      nowMs = 5_000
      mainClock.advanceTimeBy(6_000)
      assertTrue("handOff:FrameTimeout" in event, "5 s after the FIRST draw (not 5 s after the switch): $event")
      assertEquals(1, event.count { it == "shown" }, "one shown event for the start: $event")
    }
  }

  @Test fun noLoadingFrameWithoutAModeUnderNetworkFirstWithAStopOrAfterCrashRollback() {
    // No mode (the start table has not decided, or a step failed): today's loading screen only.
    loadingStart(null) { _, live1 ->
      onNodeWithTag("fallback").assertExists()
      assertTrue(differingPixels(live1, captureToImage(), "template-a5/loading-nomode.png") != 0)
    }
    // network-first has no frame until the lookup names the frame's own manifest (the host is Running by then).
    loadingStart(FrameStartMode.NetworkFirst) { _, _ -> onNodeWithTag("fallback").assertExists() }
    // The code stopped: the frame goes.
    loadingStart(FrameStartMode.Parallel) { wiring, _ ->
      runOnUiThread { wiring.loadFailed() }
      settle()
      onNodeWithTag("fallback").assertExists()
    }
    // Crash rollback decided this start: no frame whatever mode the table chose.
    loadingStart(FrameStartMode.Parallel, prepare = { it.startChosen("parallel", crashRollback = true) }) { _, _ ->
      onNodeWithTag("fallback").assertExists()
    }
  }

  @Test fun aCachedReleaseTheAppCannotReadIsTodaysStartNotACrash() {
    val store = newStore()
    recordStart(store, batchesOf { ItemScreen(itemBindings) })
    event.clear()
    val broken = CachedFrameWiring(
      store = store,
      cacheName = "app",
      keyFor = { FrameKey(it, "engine", "1", "schema", "route", "configuration", "variant") },
      cachedRelease = { error("the record is unreadable") },
      report = { event += it },
      writer = FrameWriteExecutor.Inline,
      nowMillis = { nowMs },
    ).also { KeliverCachedFrames.install(it, FrameAccounts.NONE) }.primed(FrameStartMode.Parallel)
    runSkikoComposeUiTest(size = Size(SLOT_WIDTH.toFloat(), SLOT_HEIGHT.toFloat()), density = Density(1f)) {
      mainClock.autoAdvance = false
      startLoading(broken)
      onNodeWithTag("fallback").assertExists()
    }
    assertTrue("failed:release" in event, "$event")
    assertNull(broken.startMode, "the step failed: no frame for the rest of this start")
  }

  @Test fun aFrameTheStoreCannotReadIsNoFrameAndTheLiveContentStillShowsAndRecords() {
    val store = newStore()
    val batches = batchesOf { ItemScreen(itemBindings) }
    val live1 = recordStart(store, batches)!!
    event.clear()
    // The cached release's record cannot be read (a read of the frame fails), but the release the code loaded is known: the live content
    // composes alone (no hand-off hides it), shows today's screen, and still records the next start's frame under that release.
    val newer = FrameRelease(8, "newer-manifest", "newer-modules")
    val unreadable = CachedFrameWiring(
      store = store,
      cacheName = "app",
      keyFor = { FrameKey(it, "engine", "1", "schema", "route", "configuration", "variant") },
      cachedRelease = { error("the record is unreadable") },
      report = { event += it },
      writer = FrameWriteExecutor.Inline,
      nowMillis = { nowMs },
    ).also { KeliverCachedFrames.install(it, FrameAccounts.NONE) }.primed(FrameStartMode.CacheFirst, loaded = newer)
    runSkikoComposeUiTest(size = Size(SLOT_WIDTH.toFloat(), SLOT_HEIGHT.toFloat()), density = Density(1f)) {
      mainClock.autoAdvance = false
      val feed = LiveFeed()
      val observer = startHost(unreadable, feed)
      feed(feed, batches)
      runOnUiThread { observer.laidOut() }
      assertFalse(event.any { it.startsWith("handOff:") }, "no hand-off was started: $event")
      assertEquals(0, differingPixels(live1, captureToImage(), "template-a5/unreadable-live.png"), "today's screen")
      runOnUiThread { feed.close() }
    }
    assertTrue("failed:read" in event, "the failing wiring was composed and said so: $event")
    assertNull(unreadable.startMode, "the step failed: no frame for the rest of this start")
    assertTrue(event.any { it.startsWith("written:") }, "and the live content still records: $event")
    assertNotNull(readStored(store, newer), "under the release the code loaded")
  }

  // (FrameStore itself swallows a failing disk and closes: the two seams below stand in for a failure it did not absorb.)
  @Test fun anInstallThatFailsIsNoFrameAndNeverAFailedStart() {
    installCachedFrames(
      newStore(), "app", "engine", { "config" }, { release }, { true }, { event += it },
      enabled = true, accounts = FrameAccounts.NONE, open = { _, _ -> error("the store cannot open") },
    )
    assertNull(KeliverCachedFrames.installed, "nothing installed")
    assertTrue("failed:install" in event, "$event")
  }

  @Test fun aSessionThatThrowsIsNoFrameAndNeverACrash() {
    val wiring = newWiring(newStore()).also { KeliverCachedFrames.install(it, FrameAccounts.HOST) }.primed(FrameStartMode.CacheFirst)
    val failing: (FrameStore, String?) -> Unit = { _, _ -> error("the store cannot follow") }
    assertTrue(KeliverCachedFrames.session("a", follow = failing), "the first call, failing: the prefetched responses still go")
    assertTrue("failed:session" in event, "the failure is reported, not thrown: $event")
    assertNull(wiring.startMode, "no frame for the rest of this start")
    assertTrue(KeliverCachedFrames.session("b", follow = failing), "a change of user, failing")
    assertFalse(KeliverCachedFrames.session("b", follow = failing), "the same user: nothing to drop")
  }

  @Test fun theHostsCallsInTheOrderTheStartMakesThem() {
    val wiring = newWiring(newStore()).also { KeliverCachedFrames.install(it, FrameAccounts.NONE) }
    // KeliverHost.start / MainViewController.start: begin, then the choice, then the lookup, then the code (a start's patches in this order).
    KeliverCachedFrames.beginStart()
    KeliverCachedFrames.startChosen("parallel", crashRollback = false, belowFloor = false)
    KeliverCachedFrames.lookupConfirmed()
    KeliverCachedFrames.codeLoaded(7, "manifest-sha", "module-digest")
    assertEquals(FrameStartMode.Parallel, wiring.startMode)
    assertEquals(FrameLookup.Confirmed, wiring.lookup)
    assertEquals(release, wiring.loadedRelease)
    // A `begin` that came after the others would erase them: it is the first call of `start()`, before anything the start decides.
    KeliverCachedFrames.beginStart()
    assertNull(wiring.startMode)
    assertEquals(FrameLookup.Pending, wiring.lookup)
    assertNull(wiring.loadedRelease)
    // And a failure (`codeLoadFailed`, a crash) after the choice stops this start's frame.
    KeliverCachedFrames.startChosen("cache-first", crashRollback = false)
    KeliverCachedFrames.loadFailed()
    assertTrue(wiring.stopped)
  }

  @Test fun aCachedReleaseBelowTheRaisedFloorNeverShowsItsFrame() {
    assertTrue(cachedBelowFloor(3, 5))
    assertFalse(cachedBelowFloor(5, 5))
    assertFalse(cachedBelowFloor(7, 0))
    assertTrue(cachedBelowFloor(null, 1), "no sequence recorded is 0, as the frame's identity files it")
    assertTrue(cachedBelowFloor(7, Long.MAX_VALUE), "an unreadable floor refuses all")
    val wiring = newWiring(newStore())
    wiring.startChosen("cache-first", crashRollback = false, belowFloor = cachedBelowFloor(3, 5))
    assertNull(wiring.startMode, "below the floor: no frame, whatever the table chose")
    wiring.startChosen("cache-first", crashRollback = false, belowFloor = cachedBelowFloor(5, 5))
    assertEquals(FrameStartMode.CacheFirst, wiring.startMode)
  }

  @Test fun theKeysLocaleCarriesTheConfigurationsAndTheProcessDefault() {
    assertEquals("en-US", hosttemplate.frameLocaleKey("en-US", "en-US"))
    assertEquals("en-US|hi-IN", hosttemplate.frameLocaleKey("en-US", "hi-IN"), "a per-app language only the process carries is another key")
  }

  @Test fun theSwitchOffCostsNothing() {
    assertFalse(HostFeatures.cachedFrames)
    val store = newStore()
    val root = directories.last()
    KeliverCachedFrames.uninstall()
    // The host's install call, as shipped (the switch off): nothing installed, the store never touched.
    installCachedFrames(store, "app", "engine", { error("not read") }, { error("not read") }, { error("not read") }, { error("no report") })
    assertNull(KeliverCachedFrames.installed)
    // Every hook is a no-op with nothing installed.
    KeliverCachedFrames.beginStart()
    KeliverCachedFrames.startChosen("parallel", crashRollback = false)
    KeliverCachedFrames.lookupConfirmed()
    KeliverCachedFrames.lookupFailed()
    KeliverCachedFrames.lookupNamed("m")
    KeliverCachedFrames.codeLoaded(1, "m", "d")
    KeliverCachedFrames.codeLoadedFromCache(1, "d")
    KeliverCachedFrames.loadFailed()
    KeliverCachedFrames.clear("route")
    // session() answers (the host's prefetch rule does not depend on the switch) and, with no store (switch off), touches no disk.
    assertTrue(KeliverCachedFrames.session("a", null))
    assertEquals(0L, Files.list(root).use { entries -> entries.count() }, "no file or directory was made")
    // The loading screen is today's, whatever the wiring says: the host passes null while the switch is off.
    runSkikoComposeUiTest(size = Size(SLOT_WIDTH.toFloat(), SLOT_HEIGHT.toFloat()), density = Density(1f)) {
      mainClock.autoAdvance = false
      startLoading(null)
      onNodeWithTag("fallback").assertExists()
      onAllNodesWithContentDescription("Loading", substring = true).assertCountEquals(0)
    }
  }

  @Test fun underParallelAScreenReaderHearsOneTranslatedLoadingNodeWhileTheFrameIsUp() = loadingStart(FrameStartMode.Parallel) { wiring, _ ->
    onAllNodesWithContentDescription(hosttemplate.LOADING_LABEL).assertCountEquals(1)
    onAllNodesWithContentDescription("Loading", substring = true).assertCountEquals(0) // no second node, and none in English
    runOnUiThread { wiring.lookupNamed("another-manifest-sha") }
    settle()
    onNodeWithTag("fallback").assertExists()
    onAllNodesWithContentDescription(hosttemplate.LOADING_LABEL).assertCountEquals(0)
  }

  @Test fun theFramesKeyCarriesContrastAndBoldText() {
    assertEquals("contrast=0.0;bold=0", hosttemplate.frameAccessibilityKey(0f, 0))
    assertEquals("contrast=0.0;bold=0", hosttemplate.frameAccessibilityKey(0f, Int.MAX_VALUE), "undefined is no bold text")
    assertEquals("contrast=1.0;bold=300", hosttemplate.frameAccessibilityKey(1f, 300))
  }

  @Test fun aCodeLoadFailureTakesTheFrameDown() = secondStart(FrameStartMode.CacheFirst, FrameLookup.Pending) { wiring, live1 ->
    assertEquals(0, differingPixels(live1, captureToImage(), "template-a5/stop-frame.png"))
    runOnUiThread { wiring.loadFailed() }
    mainClock.advanceTimeByFrame()
    mainClock.advanceTimeByFrame()
    assertTrue("handOff:GuestStopped" in event, "the code failed: $event")
  }

  @Test fun underParallelAFailedLookupKeepsTheFrameAsTheCachedReleaseShows() = secondStart(FrameStartMode.Parallel, FrameLookup.Pending) { wiring, live1 ->
    runOnUiThread { wiring.lookupFailed() }
    settle()
    assertFalse(event.any { it.startsWith("handOff:") }, "a failed lookup shows the cached release, so its frame: $event")
    assertEquals(0, differingPixels(live1, captureToImage(), "template-a5/parallel-failed.png"))
  }

  private companion object {
    const val SLOT_WIDTH = 360
    const val SLOT_HEIGHT = 640
    const val SETTLE = 40
  }
}

private fun <W : Any> HostProtocolAdapter<W>.widgetsUnderForTest(id: dev.keliver.protocol.Id): Map<Int, dev.keliver.widget.Widget<*>> =
  @OptIn(dev.keliver.protocol.KeliverFrameMarksApi::class)
  widgetsUnder(id).associate { it.id.value to it.widget }
