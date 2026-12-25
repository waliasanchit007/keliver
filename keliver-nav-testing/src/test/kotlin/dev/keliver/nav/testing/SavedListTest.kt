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
@file:OptIn(ExperimentalKeliverNavApi::class, ExperimentalKeliverHostFeaturesApi::class)

package dev.keliver.nav.testing

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.Snapshot
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.foundation.lazy.LazyColumn
import dev.keliver.compose.foundation.lazy.LazyListState
import dev.keliver.compose.foundation.lazy.LazyRow
import dev.keliver.compose.foundation.lazy.rememberLazyListState
import dev.keliver.compose.material3.Text
import dev.keliver.compose.root.protocol.guest.KeliverComposeProtocolWidgetSystemFactory
import dev.keliver.nav.ExperimentalKeliverNavApi
import dev.keliver.nav.KeliverNavController
import dev.keliver.nav.KeliverNavEntryRetention
import dev.keliver.nav.KeliverNavHost
import dev.keliver.nav.KeliverNavKind
import dev.keliver.nav.KeliverNavKinds
import dev.keliver.nav.KeliverNavPrepare
import dev.keliver.nav.KeliverNavRetention
import dev.keliver.nav.core.CoreKeliverNavFrame
import dev.keliver.nav.rememberKeliverNavController
import dev.keliver.protocol.Change
import dev.keliver.protocol.EventTag
import dev.keliver.protocol.Id
import dev.keliver.protocol.RedwoodVersion
import dev.keliver.protocol.WidgetTag
import dev.keliver.protocol.guest.DefaultGuestProtocolAdapter
import dev.keliver.protocol.guest.ProtocolRedwoodComposition
import dev.keliver.protocol.host.hostRedwoodVersion
import dev.keliver.treehouse.AppLifecycle
import dev.keliver.treehouse.CancellableService
import dev.keliver.treehouse.OnBackPressedCallbackService
import dev.keliver.treehouse.StandardAppLifecycle
import dev.keliver.treehouse.StateSnapshot
import dev.keliver.treehouse.TreehouseUi
import dev.keliver.treehouse.ZiplineTreehouseUi
import dev.keliver.treehouse.asZiplineTreehouseUi
import dev.keliver.ui.Cancellable
import dev.keliver.ui.OnBackPressedCallback
import dev.keliver.ui.OnBackPressedDispatcher
import dev.keliver.ui.UiConfiguration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json

/**
 * What a list's rows saved, in the screen of a kind: saved in the kind's prepared composition, restored inline (nothing is prepared after
 * a rotation or a process death), so under other keys. keliver-nav finds the list's own value, and the list its rows' and those of a list
 * inside a row.
 */
class SavedListTest {
  /** What each row holds, in the screen on show (it has its route) and in the prepared one (it has none yet). */
  private val typed = mutableMapOf<String, MutableState<String>>()
  private val prepared = mutableMapOf<String, MutableState<String>>()

  @Composable
  private fun Row(name: String, profile: Route.Profile?) {
    Text(name)
    val rows = if (profile == null) prepared else typed
    rows[name] = rememberSaveable { mutableStateOf("") }
  }

  private lateinit var list: LazyListState

  private val kind = KeliverNavKind.simple<Route, Route.Profile>("profile", { it as? Route.Profile }) { profile ->
    LazyColumn(state = rememberLazyListState().also { list = it }) {
      items(100, key = { "row-$it" }) { index ->
        Row("row $index", profile)
        if (index == 3) LazyRow { items(5) { Row("inner $it", profile) } }
      }
    }
  }

  private object Routes : KSerializer<Route> {
    override val descriptor = PrimitiveSerialDescriptor("Route", PrimitiveKind.INT)

    override fun serialize(encoder: Encoder, value: Route) = encoder.encodeInt((value as? Route.Profile)?.id ?: -1)

    override fun deserialize(decoder: Decoder): Route = decoder.decodeInt().let { if (it == -1) Route.Home else Route.Profile(it) }
  }

  private lateinit var nav: KeliverNavController<Route>

  /** One life of the guest: [registry] is all that outlives it. */
  private inner class Life(private val scope: TestScope, saved: Map<String, List<Any?>>? = null) {
    val registry = SaveableStateRegistry(saved) { true }
    private val clock = BroadcastFrameClock()
    private val job = Job()
    private val adapter = DefaultGuestProtocolAdapter(hostVersion = hostRedwoodVersion, widgetSystemFactory = KeliverComposeProtocolWidgetSystemFactory)
    private val composition = ProtocolRedwoodComposition(
      scope = CoroutineScope(StandardTestDispatcher(scope.testScheduler) + clock + job),
      guestAdapter = adapter,
      widgetVersion = UInt.MAX_VALUE,
      onBackPressedDispatcher = object : OnBackPressedDispatcher {
        override fun addCallback(onBackPressedCallback: OnBackPressedCallback) = object : Cancellable {
          override fun cancel() = Unit
        }
      },
      saveableStateRegistry = registry,
      uiConfigurations = MutableStateFlow(UiConfiguration()),
    )
    private var frame = 0L

    init {
      composition.setContent {
        nav = rememberKeliverNavController(Route.Home, Routes)
        CompositionLocalProvider(
          LocalHostFeatures provides setOf(KeliverHostFeatures.NAV_RETAINED_CONTAINER_1, KeliverHostFeatures.NAV_RETAINED_CONTAINER_2),
        ) {
          KeliverNavHost(nav, KeliverNavRetention(CoreKeliverNavFrame, 2), { KeliverNavEntryRetention.Retain }, KeliverNavKinds(kind)) { route ->
            if (route is Route.Profile) kind.Destination(route) else KeliverNavPrepare(nav, kind)
          }
        }
      }
      settle()
    }

    fun settle() {
      repeat(20) {
        Snapshot.sendApplyNotifications()
        scope.testScheduler.runCurrent()
        scope.testScheduler.advanceTimeBy(16)
        clock.sendFrame(++frame * 16_000_000L)
        scope.testScheduler.runCurrent()
        adapter.takeChanges()
      }
    }

    fun end(): Map<String, List<Any?>> = registry.performSave().also {
      composition.cancel()
      job.cancel()
    }
  }

  @Test fun aListsRowsComeBackWithTheirState() = runTest { rowsComeBack { it } }

  /** The same with what a rotation does between the two: the guest writes its values as text for the host, and reads them from it. */
  @Test fun aRowOfAPreparedScreenKeepsItsStateAcrossARotation() = runTest { rowsComeBack(::throughTheHost) }

  private fun TestScope.rowsComeBack(kept: (Map<String, List<Any?>>) -> Map<String, List<Any?>>) {
    val first = Life(this)
    val row = prepared.getValue("row 2")
    nav.navigate(Route.Profile(7))
    first.settle()
    assertSame(row, typed.getValue("row 2"), "the screen on show is the prepared one")
    typed.getValue("row 2").value = "a comment"
    typed.getValue("inner 1").value = "another"
    var saved = kept(first.end())

    // The second life saves from the inline place.
    repeat(2) {
      typed.clear()
      val next = Life(this, saved)
      assertEquals(listOf(Route.Home, Route.Profile(7)), nav.backstack)
      assertEquals("a comment", typed.getValue("row 2").value)
      assertEquals("another", typed.getValue("inner 1").value)
      assertEquals("", typed.getValue("row 4").value)
      saved = kept(next.end())
    }
  }

  /** A kind's rows have the same keys for every item: what the user typed for one item must not come up in the next. */
  @Test fun aRowBeyondTheWindowStartsAfreshInTheNextVisit() = runTest { rowsOfTwoVisits { it } }

  @Test fun aRowOfASecondVisitKeepsItsStateAcrossARotation() = runTest { rowsOfTwoVisits(::throughTheHost) }

  private fun TestScope.rowsOfTwoVisits(kept: (Map<String, List<Any?>>) -> Map<String, List<Any?>>) {
    fun Life.openRow60(id: Int): MutableState<String> {
      nav.navigate(Route.Profile(id))
      settle()
      list.requestScrollToItem(60)
      settle()
      return typed.getValue("row 60")
    }

    val first = Life(this)
    val ofSeven = first.openRow60(7)
    ofSeven.value = "about 7"
    // Scrolled away and back within one visit, the row has its text.
    list.requestScrollToItem(0)
    first.settle()
    typed.clear()
    list.requestScrollToItem(60)
    first.settle()
    assertEquals("about 7", typed.getValue("row 60").value)

    nav.pop()
    first.settle()
    typed.clear()
    val ofEight = first.openRow60(8)
    assertEquals("", ofEight.value)
    ofEight.value = "about 8"
    var saved = kept(first.end())
    repeat(2) {
      typed.clear()
      val next = Life(this, saved)
      assertEquals(listOf(Route.Home, Route.Profile(8)), nav.backstack)
      // The position is the host's to report, and there is none here: the row waits until the list is scrolled to it.
      list.requestScrollToItem(60)
      next.settle()
      assertEquals("about 8", typed.getValue("row 60").value)
      saved = kept(next.end())
    }
  }

  /** [values] saved by a guest as Treehouse asks for them, and read by the next one. */
  private fun throughTheHost(values: Map<String, List<Any?>>): Map<String, List<Any?>> {
    val saving = guest(null) { registry ->
      for ((key, list) in values) for (value in list) registry.registerProvider(key) { value }
    }
    val snapshot = checkNotNull(saving.snapshotState())
    saving.close()
    assertEquals(emptyList(), snapshot.notSaved)
    val read = mutableMapOf<String, List<Any?>>()
    guest(snapshot) { registry ->
      for ((key, list) in values) read[key] = list.map { registry.consumeRestored(key) }
    }.close()
    return read
  }

  private fun guest(restored: StateSnapshot?, use: (SaveableStateRegistry) -> Unit): ZiplineTreehouseUi {
    val screen = object : TreehouseUi {
      @Composable
      override fun Show() {
        val registry = LocalSaveableStateRegistry.current!!
        remember(registry) { registry.also(use) }
      }
    }
    val lifecycle = StandardAppLifecycle(KeliverComposeProtocolWidgetSystemFactory, Json, UInt.MAX_VALUE).also { it.start(NoFrames) }
    return screen.asZiplineTreehouseUi(lifecycle).also { it.start(Host(restored)) }
  }

  private class Host(override val stateSnapshot: StateSnapshot?) : ZiplineTreehouseUi.Host {
    override val uiConfigurations = MutableStateFlow(UiConfiguration())

    override fun sendChanges(changes: List<Change>) = Unit

    override fun addOnBackPressedCallback(onBackPressedCallbackService: OnBackPressedCallbackService): CancellableService = error("unexpected")
  }

  private object NoFrames : AppLifecycle.Host {
    override val hostProtocolVersion: RedwoodVersion get() = hostRedwoodVersion
    override val hostFeatures: List<String> get() = emptyList()

    override fun requestFrame() = Unit

    override fun onUnknownEvent(widgetTag: WidgetTag, tag: EventTag) = error("unexpected")

    override fun onUnknownEventNode(id: Id, tag: EventTag) = error("unexpected")

    override fun handleUncaughtException(exception: Throwable) = throw exception
  }
}
