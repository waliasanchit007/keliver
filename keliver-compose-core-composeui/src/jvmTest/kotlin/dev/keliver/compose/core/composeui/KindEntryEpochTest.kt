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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.foundation.lazy.LazyColumn
import dev.keliver.compose.foundation.lazy.items
import dev.keliver.compose.material3.Text as GuestText
import dev.keliver.nav.ExperimentalKeliverNavApi
import dev.keliver.nav.KeliverNavController
import dev.keliver.nav.KeliverNavEntryRetention
import dev.keliver.nav.KeliverNavHost
import dev.keliver.nav.KeliverNavKind
import dev.keliver.nav.KeliverNavKinds
import dev.keliver.nav.KeliverNavPrepare
import dev.keliver.nav.KeliverNavRetention
import dev.keliver.nav.KeliverNavTestingApi
import dev.keliver.nav.LocalKeliverNavEntryLoopContext
import dev.keliver.nav.core.CoreKeliverNavFrame
import dev.keliver.nav.rememberKeliverNavController
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * NF5 B2 S1, T2 for one composition: keliver-nav's prepared simple kind on B0's real retained container, guest and host
 * joined by the real protocol (JSON). The entry's state is published by the MAIN composition and its content by the
 * entry's OWN, from two recomposers with a frame clock each, so every order of the two is forced and the epoch rule
 * (I14, `RetainedEntryStatesTest`) is shown to hold for what keliver-nav emits; and I4b: binding keeps the host's widgets.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalKeliverNavApi::class, ExperimentalKeliverHostFeaturesApi::class, KeliverNavTestingApi::class)
class KindEntryEpochTest {
  private sealed interface Route {
    data object List : Route
    data class Detail(val id: Int) : Route
    data object Other : Route
  }

  private class Back : HostBackDispatcher {
    val callbacks = mutableListOf<dev.keliver.ui.OnBackPressedCallback>()

    override fun onBackPressed() {
      callbacks.lastOrNull { it.isEnabled }?.handleOnBackPressed()
    }

    override fun addCallback(onBackPressedCallback: dev.keliver.ui.OnBackPressedCallback): dev.keliver.ui.Cancellable {
      callbacks += onBackPressedCallback
      return object : dev.keliver.ui.Cancellable {
        override fun cancel() {
          callbacks -= onBackPressedCallback
        }
      }
    }
  }

  private class Rig(
    val features: Set<String> = setOf(KeliverHostFeatures.NAV_RETAINED_CONTAINER_1, KeliverHostFeatures.NAV_RETAINED_CONTAINER_2),
    /** False: the host declares no kind at all (an app that has none, on a container that has `@2`). */
    val kinds: Boolean = true,
    /** A second kind (for [Route.Other]), prepared too. */
    val twoKinds: Boolean = false,
    /** Shared by two rigs: what a guest's code swap must not disturb. */
    val disposed: MutableList<String> = mutableListOf(),
  ) {
    val back = Back()
    val host = KindGuestHost(back)
    val effects = mutableListOf<String>()
    val kind = KeliverNavKind.simple<Route, Route.Detail>("detail", { it as? Route.Detail }) { route ->
      GuestText("detail ${route?.id}")
      LaunchedEffect(route) { effects += "load ${route?.id}" }
      DisposableEffect(route) { onDispose { disposed += "detail ${route?.id}" } }
    }
    val second = KeliverNavKind.simple<Route, Route.Other>("other", { it as? Route.Other }) { route ->
      GuestText("other ${route != null}")
      DisposableEffect(route) { onDispose { disposed += "other ${route != null}" } }
    }
    lateinit var nav: KeliverNavController<Route>

    fun start(test: ComposeUiTest) {
      host.setContent {
        nav = rememberKeliverNavController(Route.List)
        CompositionLocalProvider(
          LocalHostFeatures provides features,
          LocalKeliverNavEntryLoopContext provides host::entryContext,
        ) {
          val screen: @Composable (Route) -> Unit = { route ->
            when (route) {
              Route.List -> GuestText("list")
              is Route.Detail -> kind.Destination(route)
              Route.Other -> second.Destination(Route.Other)
            }
          }
          val retention = KeliverNavRetention(CoreKeliverNavFrame, 2)
          if (kinds) {
            val all = if (twoKinds) KeliverNavKinds(kind, second) else KeliverNavKinds(kind)
            KeliverNavHost(nav, retention, { KeliverNavEntryRetention.Retain }, all, screen)
            KeliverNavPrepare(nav, kind)
            if (twoKinds) KeliverNavPrepare(nav, second)
          } else {
            KeliverNavHost(nav, retention, { KeliverNavEntryRetention.Retain }, screen)
          }
        }
      }
      test.setContent {
        CompositionLocalProvider(LocalHostBackDispatcher provides back) { host.root.Render(null) }
      }
      sync(test)
    }

    /** Frames on every clock until the guest has nothing more, each applied, and the host's frame after each. */
    fun sync(test: ComposeUiTest) {
      repeat(8) {
        host.pump()
        test.waitForIdle()
        host.entryClocks.toList().forEach {
          host.pump(it)
          test.waitForIdle()
        }
      }
    }

    fun container(): ComposeUiExtraRetained = host.root.widgets.single() as ComposeUiExtraRetained

    fun entries(): List<ComposeUiExtraRetainedEntry> = container().entries.widgets.map { it as ComposeUiExtraRetainedEntry }
  }

  private fun ComposeUiTest.assertDrawn(text: String) = onNodeWithText(text).assertIsDisplayed()

  private fun ComposeUiTest.assertNoNode(vararg texts: String) {
    for (t in texts) onAllNodesWithText(t).assertCountEquals(0)
  }

  @Test
  fun thePreparedEntryIsInTheContainerAndNeverDrawn() = runComposeUiTest {
    val r = Rig()
    try {
      r.start(this)
      assertDrawn("list")
      assertNoNode("detail null")
      val prepared = r.entries().single { it.state == ENTRY_STATE_PREPARED }
      assertEquals(1, prepared.epoch)
      assertEquals(1, prepared.contentEpoch, "its content root carries the epoch it was composed for")
      assertEquals(emptyList(), r.effects, "I6: nothing ran")
    } finally {
      r.host.close()
    }
  }

  @Test
  fun anOrdinaryEntryDeclaresItsStateAndAnEpochRootToo() = runComposeUiTest {
    // DeclaredEntry: in a container with kinds every entry declares, or the container's order rule would apply to the whole.
    val r = Rig()
    try {
      r.start(this)
      val list = r.entries().single { it.state == ENTRY_STATE_SHOWN }
      assertEquals(1, list.epoch)
      assertEquals(1, list.contentEpoch)
      r.nav.navigate(Route.List)
      r.sync(this)
      // The stack first, then what is prepared (the container shows the entry declared Shown, wherever it is).
      assertEquals(listOf(ENTRY_STATE_RETAINED, ENTRY_STATE_SHOWN, ENTRY_STATE_PREPARED), r.entries().map { it.state })
      assertEquals(listOf(1, 1, 1), r.entries().map { it.contentEpoch })
    } finally {
      r.host.close()
    }
  }

  @Test
  fun stateFirstTheListStaysUntilTheContentsFrame() = runComposeUiTest {
    val r = Rig()
    try {
      r.start(this)
      r.nav.navigate(Route.Detail(7))
      // Only the main composition's frame: the entry is (Shown, 2) over content of epoch 1: Pending, never drawn.
      r.host.pump(r.host.mainClock)
      waitForIdle()
      assertDrawn("list")
      assertNoNode("detail 7", "detail null")
      // The entry's frame: the content of epoch 2, and now the entry shows.
      r.host.pump(r.host.entryClocks.single())
      waitForIdle()
      assertDrawn("detail 7")
      assertNoNode("list")
    } finally {
      r.host.close()
    }
  }

  @Test
  fun contentFirstTheBoundContentIsInertUntilTheStatesFrame() = runComposeUiTest {
    val r = Rig()
    try {
      r.start(this)
      r.nav.navigate(Route.Detail(7))
      // Only the entry's frame: epoch-2 content under (Prepared, 1): Pending, never drawn, the list undisturbed.
      r.host.pump(r.host.entryClocks.single())
      waitForIdle()
      assertDrawn("list")
      assertNoNode("detail 7", "detail null")
      r.host.pump(r.host.mainClock)
      waitForIdle()
      assertDrawn("detail 7")
      assertNoNode("list")
    } finally {
      r.host.close()
    }
  }

  @Test
  fun onOneFrameOfBothTheBindShowsAtOnce() = runComposeUiTest {
    val r = Rig()
    try {
      r.start(this)
      r.nav.navigate(Route.Detail(7))
      Snapshot.sendApplyNotifications()
      r.sync(this)
      assertDrawn("detail 7")
      assertEquals(listOf("load 7"), r.effects, "released after the bind applied: the unbound key's block never ran")
    } finally {
      r.host.close()
    }
  }

  @Test
  fun backParksAndTheParkIsInThePreparedStateBeforeItsContentIsDrawable() = runComposeUiTest {
    val r = Rig()
    try {
      r.start(this)
      r.nav.navigate(Route.Detail(7))
      r.sync(this)
      r.nav.pop()
      // The main's frame alone: (Prepared, 3) over epoch-2 content: the list (the entry below) is what is drawn.
      r.host.pump(r.host.mainClock)
      waitForIdle()
      assertDrawn("list")
      assertNoNode("detail 7")
      r.sync(this)
      assertDrawn("list")
      assertNoNode("detail 7", "detail null")
      val parked = r.entries().single { it.state == ENTRY_STATE_PREPARED }
      assertEquals(3, parked.epoch)
      assertEquals(3, parked.contentEpoch)
    } finally {
      r.host.close()
    }
  }

  // The content is told of a park one frame after the pop. In that frame and until it, whichever recomposer runs first,
  // the entry is Pending: declared at the new epoch over content of the old one.

  @Test
  fun aParkIsToldToTheContentAFrameLateWithTheMainRecomposerFirst() = lateParkIsNeverDrawn(mainFirst = true)

  @Test
  fun aParkIsToldToTheContentAFrameLateWithTheEntrysRecomposerFirst() = lateParkIsNeverDrawn(mainFirst = false)

  private fun lateParkIsNeverDrawn(mainFirst: Boolean) = runComposeUiTest {
    val r = Rig()
    try {
      r.start(this)
      r.nav.navigate(Route.Detail(7))
      r.sync(this)
      val entry = r.entries().single { it.state == ENTRY_STATE_SHOWN }
      r.nav.pop()
      val clocks = listOf(r.host.mainClock, r.host.entryClocks.single()).let { if (mainFirst) it else it.reversed() }
      // The back's frame.
      clocks.forEach {
        r.host.pump(it)
        waitForIdle()
      }
      assertEquals(ENTRY_STATE_PREPARED to 3, entry.state to entry.epoch)
      assertEquals(2, entry.contentEpoch, "the content was not composed in the back's frame")
      assertDrawn("list")
      assertNoNode("detail 7", "detail null")
      // The next one tells the content, and the one after it composes it at the latest.
      repeat(2) {
        clocks.forEach {
          r.host.pump(it)
          waitForIdle()
        }
        assertDrawn("list")
        assertNoNode("detail 7", "detail null")
      }
      assertEquals(3, entry.contentEpoch)
      assertDrawn("list")
      assertNoNode("detail 7", "detail null")
    } finally {
      r.host.close()
    }
  }

  // Another row tapped in the frame after the back, before the content was told of the park: the tap composes the park and binds the
  // same entry. The host draws the list until item 8's content is there, whichever recomposer's changes come first.

  @Test
  fun aTapRightAfterABackBindsTheKeptEntryWithTheMainRecomposerFirst() = quickTapShowsOnlyTheNewItem(mainFirst = true)

  @Test
  fun aTapRightAfterABackBindsTheKeptEntryWithTheEntrysRecomposerFirst() = quickTapShowsOnlyTheNewItem(mainFirst = false)

  private fun quickTapShowsOnlyTheNewItem(mainFirst: Boolean) = runComposeUiTest {
    val r = Rig()
    try {
      r.start(this)
      r.nav.navigate(Route.Detail(7))
      r.sync(this)
      val entry = r.entries().single { it.state == ENTRY_STATE_SHOWN }
      r.nav.pop()
      val clocks = listOf(r.host.mainClock, r.host.entryClocks.single()).let { if (mainFirst) it else it.reversed() }
      clocks.forEach {
        r.host.pump(it)
        waitForIdle()
      }
      assertDrawn("list")
      assertEquals(2, entry.contentEpoch, "the content has not been told of the park")
      r.nav.navigate(Route.Detail(8))
      r.host.pump(clocks[0])
      waitForIdle()
      assertDrawn("list")
      assertNoNode("detail 7", "detail null", "detail 8")
      r.host.pump(clocks[1])
      waitForIdle()
      assertDrawn("detail 8")
      assertNoNode("list", "detail 7", "detail null")
      r.sync(this)
      assertDrawn("detail 8")
      assertEquals(ENTRY_STATE_SHOWN to 4, entry.state to entry.epoch, "the kept entry itself")
      assertEquals(4, entry.contentEpoch)
      assertEquals(listOf("load 7", "load 8"), r.effects, "the shell's own effect never ran")
      assertEquals(1, r.host.entryClocks.size, "no other entry was composed")
    } finally {
      r.host.close()
    }
  }

  @Test
  fun aGuestLazyListInAHeldEntryComposesItsFirstWindowWithoutAnEffect() = runComposeUiTest {
    // Ported from the B1 spike's `aGuestLazyListInAHeldEntryNeedsNoEffect`. A prepared entry's effects are held until the bind,
    // and the guest's LazyColumn sizes its window from the host's viewport report (an event that writes state): its first
    // window needs no effect, so the rows reach the host while the entry is only prepared.
    val r = RevealRig(
      marked = false,
      detail = { _, route ->
        LazyColumn {
          items((0 until 100).toList()) { GuestText("row $it of ${route?.id}") }
        }
      },
    )
    try {
      r.start(this)
      assertTrue("row 0 of null" in r.wireText(), "the prepared entry's first window reached the host")
      assertNoNode("row 0 of null")
      r.nav.navigate(RevealRoute.Detail(7))
      r.sync(this)
      assertDrawn("row 0 of 7")
    } finally {
      r.host.close()
    }
  }

  @Test
  fun aBoundSimpleKindKeepsItsPreparedHostNodes() = runComposeUiTest {
    // I4b: binding is a property update on the nodes the entry already has.
    val r = Rig()
    try {
      r.start(this)
      val preparedEntry = r.entries().single { it.state == ENTRY_STATE_PREPARED }
      val rootBefore = preparedEntry.content.widgets.single()
      val widgetsBefore = (rootBefore as ComposeUiExtraContentEpoch).content.widgets.toList()
      val createdBefore = r.host.batches.flatten().count { it is dev.keliver.protocol.Create }
      r.nav.navigate(Route.Detail(7))
      r.sync(this)
      val shown = r.entries().single { it.state == ENTRY_STATE_SHOWN }
      assertSame(preparedEntry, shown, "the same entry widget")
      assertSame(rootBefore, shown.content.widgets.single(), "the same content root")
      val widgetsAfter = (shown.content.widgets.single() as ComposeUiExtraContentEpoch).content.widgets
      assertEquals(widgetsBefore.size, widgetsAfter.size)
      widgetsBefore.zip(widgetsAfter).forEach { (a, b) -> assertSame(a, b, "the same host widget, updated in place") }
      val createdAfter = r.host.batches.flatten().count { it is dev.keliver.protocol.Create }
      assertEquals(createdBefore, createdAfter, "the bind and the first draw create no widget")
      assertDrawn("detail 7")
    } finally {
      r.host.close()
    }
  }

  @Test
  fun aHostWithoutContainer2GetsNoEntryStateAtAll() = runComposeUiTest {
    // I8: an old host (no `@2`) never receives the new extras; the kind's screen composes inline.
    val r = Rig(features = setOf(KeliverHostFeatures.NAV_RETAINED_CONTAINER_1))
    try {
      r.start(this)
      assertTrue(r.host.batches.flatten().none { it is dev.keliver.protocol.Create && it.tag.value % 1_000_000 == 509 }, "no ExtraContentEpoch")
      r.nav.navigate(Route.Detail(7))
      r.sync(this)
      assertDrawn("detail 7")
    } finally {
      r.host.close()
    }
  }

  /** The changes an app WITHOUT kinds sends over a navigation to a screen and back, on a host with [features]. */
  private fun plainWire(features: Set<String>): List<List<dev.keliver.protocol.Change>> {
    var wire: List<List<dev.keliver.protocol.Change>> = emptyList()
    runComposeUiTest {
      val r = Rig(features = features, kinds = false)
      try {
        r.start(this)
        r.nav.navigate(Route.Detail(7))
        r.sync(this)
        assertDrawn("detail 7")
        r.nav.pop()
        r.sync(this)
        assertDrawn("list")
        wire = r.host.batches.toList()
      } finally {
        r.host.close()
      }
    }
    return wire
  }

  @Test
  fun aContainer2HostWithAnAppThatHasNoKindsSendsWhatThePlainPathSends() {
    val container1 = setOf(KeliverHostFeatures.NAV_RETAINED_CONTAINER_1)
    val container2 = container1 + KeliverHostFeatures.NAV_RETAINED_CONTAINER_2
    val plain = plainWire(container1)
    val withContainer2 = plainWire(container2)
    assertTrue(plain.isNotEmpty())
    assertEquals(plain, withContainer2, "no extra change on the wire: no entry state, no epoch root, no content epoch")
    assertTrue(withContainer2.flatten().none { it is dev.keliver.protocol.Create && it.tag.value % 1_000_000 == 509 }, "no ExtraContentEpoch")
  }

  @Test
  fun closingTheGuestDisposesABoundAndAPreparedEntryAndASwappedGuestStartsClean() {
    val disposed = mutableListOf<String>()
    runComposeUiTest {
      val r = Rig(twoKinds = true, disposed = disposed)
      r.start(this)
      r.nav.navigate(Route.Detail(7)) // the detail entry is BOUND; the second kind's is still PREPARED
      r.sync(this)
      assertDrawn("detail 7")
      assertEquals(listOf(ENTRY_STATE_RETAINED, ENTRY_STATE_SHOWN, ENTRY_STATE_PREPARED), r.entries().map { it.state })
      disposed.clear()
      r.host.close() // the guest is closed (a code swap's first half)
      assertTrue(r.host.uncaught.isEmpty(), "nothing was reported: ${r.host.uncaught}")
      assertTrue("detail 7" in disposed, "the bound entry's content was disposed: $disposed")
      assertTrue("other false" in disposed, "the prepared entry's content was disposed: $disposed")
      // Closing again is harmless.
      r.host.close()
    }
    // The swap's second half: a new guest on a new host tree starts from nothing and works.
    runComposeUiTest {
      val r = Rig(twoKinds = true, disposed = disposed)
      try {
        r.start(this)
        assertEquals(listOf(ENTRY_STATE_SHOWN, ENTRY_STATE_PREPARED, ENTRY_STATE_PREPARED), r.entries().map { it.state })
        r.nav.navigate(Route.Detail(7))
        r.sync(this)
        assertDrawn("detail 7")
        assertEquals(listOf("load 7"), r.effects, "this guest's own effects only")
        assertTrue(r.host.uncaught.isEmpty(), "${r.host.uncaught}")
      } finally {
        r.host.close()
      }
    }
  }
}
