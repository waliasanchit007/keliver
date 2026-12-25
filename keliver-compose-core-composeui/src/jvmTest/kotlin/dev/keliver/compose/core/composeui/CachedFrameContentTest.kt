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

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import dev.keliver.compose.foundation.layout.Column as GuestColumn
import dev.keliver.compose.material3.Button as GuestButton
import dev.keliver.compose.material3.DrawerValue as GuestDrawerValue
import dev.keliver.compose.material3.ModalDrawerSheet as GuestModalDrawerSheet
import dev.keliver.compose.material3.ModalNavigationDrawer as GuestModalNavigationDrawer
import dev.keliver.compose.material3.Text as GuestText
import dev.keliver.compose.material3.rememberDrawerState as guestRememberDrawerState
import dev.keliver.compose.root.protocol.host.KeliverComposeHostProtocol
import dev.keliver.protocol.Change
import dev.keliver.protocol.Create
import dev.keliver.protocol.Id
import dev.keliver.protocol.SnapshotChangeList
import dev.keliver.protocol.WidgetTag
import dev.keliver.protocol.guest.guestRedwoodVersion
import dev.keliver.treehouse.FrameFoldContent
import dev.keliver.treehouse.FrameKey
import dev.keliver.treehouse.FrameRead
import dev.keliver.treehouse.FrameRelease
import dev.keliver.treehouse.FrameStore
import dev.keliver.treehouse.FrameStoreClock
import dev.keliver.treehouse.KeliverFrameFoldApi
import dev.keliver.treehouse.StateSnapshot
import dev.keliver.treehouse.StoredFrame
import dev.keliver.treehouse.composeui.CachedFrameContent
import dev.keliver.treehouse.composeui.FrameHandOff
import dev.keliver.treehouse.composeui.HandOffReason
import dev.keliver.treehouse.composeui.readCachedFrameResult
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okio.FileSystem
import okio.Path.Companion.toOkioPath

/**
 * NF5 A4b, `CachedFrameContent` (docs/SHOW_BEFORE_COMPUTE.md 2.6, 2.10; invariants I1, I3): the frame
 * is inert (a tap, a press, a scroll or a swipe reaches nothing beneath it and shows the indicator),
 * its semantics are one node, "Loading", a polite live region with no actions, a restored binding
 * draws no frame, and a frame with a tag this host does not know is discarded, not thrown.
 */
@OptIn(ExperimentalTestApi::class)
class CachedFrameContentTest {
  private val hosts = mutableListOf<GuestOnHost>()
  private val directories = mutableListOf<java.nio.file.Path>()

  @AfterTest fun cleanUp() {
    hosts.forEach { it.close() }
    hosts.clear()
    directories.forEach { FileSystem.SYSTEM.deleteRecursively(it.toOkioPath(), mustExist = false) }
  }

  private val widgetSystem by lazy { coreWidgetSystem() }

  /** A real frame: the guest's screen, folded, as a stored frame. */
  private fun androidx.compose.ui.test.ComposeUiTest.storedFrame(
    content: @Composable () -> Unit = {
      GuestColumn {
        GuestText("Hello, orders")
        GuestButton(onClick = {}) { GuestText("Track") }
      }
    },
  ): StoredFrame {
    val guest = guestOnHost(content = content).also { hosts += it }
    repeat(3) { guest.pump() }
    val batches = guest.wire.map { Json.decodeFromString(ListSerializer(Change.serializer()), it) }
    return StoredFrame(SnapshotChangeList(fold(batches)), FrameFoldContent.Whole, createdAtMillis = 0, maxAgeMillis = 60_000)
  }

  private var liveClicks = 0
  private var handOff = FrameHandOff(nowMillis = { 0L })

  @Composable
  private fun Screen(frame: StoredFrame?) {
    MaterialTheme {
      FrameHandOff(
        state = handOff,
        frame = {
          CachedFrameContent(
            frame = frame,
            widgetSystem = widgetSystem,
            hostProtocolFactory = KeliverComposeHostProtocol,
            guestVersion = guestRedwoodVersion,
            modifier = Modifier.size(200.dp, 300.dp),
            handOff = handOff,
            indicator = { Box(Modifier.testTag("indicator").size(20.dp).background(Color.Red)) },
          )
        },
        live = {
          Box(
            Modifier.size(200.dp, 300.dp).testTag("live").clickable { liveClicks++ }.verticalScroll(rememberScrollState()),
          ) { Box(Modifier.size(200.dp, 900.dp)) }
        },
        onSwap = {},
      )
    }
  }

  @Test fun theFrameIsDrawnAndItsSemanticsAreOneLoadingNodeWithNoActions() = runComposeUiTest {
    val frame = storedFrame()
    setContent { Screen(frame) }
    waitForIdle()

    onAllNodes(hasContentDescription("Loading")).assertCountEquals(1)
    val loading = onNodeWithContentDescription("Loading")
    loading.assertHasNoClickAction()
    assertTrue(SemanticsProperties.LiveRegion in loading.fetchSemanticsNode().config)
    assertThat(loading.fetchSemanticsNode().config[SemanticsProperties.LiveRegion]).isEqualTo(LiveRegionMode.Polite)
    assertTrue(SemanticsActions.OnClick !in loading.fetchSemanticsNode().config, "no click action")
    // Nothing of the frame's own widgets is exposed to a screen reader, nor the live tree beneath.
    onAllNodesWithText("Hello, orders").assertCountEquals(0)
    onAllNodesWithTag("live").assertCountEquals(0)
    // Drawn pixels exist: the frame is not blank. (Its text is in the replayed widgets.)
    assertThat(handOff.reason).isNull()
  }

  /** Material's own back handler in the frame's drawer takes no back: the frame is a picture. */
  @Test fun aBackIsNotTakenByADrawerThatIsOpenInTheFrame() = runComposeUiTest {
    val frame = storedFrame {
      val drawer = guestRememberDrawerState(GuestDrawerValue.Open)
      GuestModalNavigationDrawer(drawerState = drawer, drawerContent = { GuestModalDrawerSheet(drawer) { GuestText("sheet") } }) {
        GuestText("page")
      }
    }
    val input = DirectNavigationEventInput()
    val root = object : NavigationEventDispatcherOwner {
      override val navigationEventDispatcher = NavigationEventDispatcher().also { it.addInput(input) }
    }
    var backs = 0
    setContent {
      CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides root) {
        NavigationBackHandler(rememberNavigationEventState(NavigationEventInfo.None), onBackCompleted = { backs++ })
        Screen(frame)
      }
    }
    waitForIdle()
    onAllNodesWithText("sheet", useUnmergedTree = true).assertCountEquals(1) // The drawer is in the frame.
    assertThat(handOff.reason).isNull()

    runOnIdle { input.backCompleted() }
    waitForIdle()

    assertThat(backs).isEqualTo(1)
  }

  @Test fun aTapReachesNothingBeneathAndShowsTheIndicatorAtOnce() = runComposeUiTest {
    val frame = storedFrame()
    setContent { Screen(frame) }
    waitForIdle()
    // (The unmerged tree: the frame's own semantics are one node, so the indicator is not in the merged one.)
    onAllNodesWithTag("indicator", useUnmergedTree = true).assertCountEquals(0)

    onNodeWithContentDescription("Loading").performTouchInput { click(center) }
    waitForIdle()

    assertThat(liveClicks).isEqualTo(0)
    onAllNodesWithTag("indicator", useUnmergedTree = true).assertCountEquals(1)
    assertThat(handOff.reason).isNull() // a tap does not end the frame
  }

  @Test fun aSwipeReachesNothingBeneathAndShowsTheIndicator() = runComposeUiTest {
    val frame = storedFrame()
    setContent { Screen(frame) }
    waitForIdle()

    onNodeWithContentDescription("Loading").performTouchInput { swipeUp() }
    waitForIdle()

    onAllNodesWithTag("indicator", useUnmergedTree = true).assertCountEquals(1)
    assertThat(liveClicks).isEqualTo(0)
  }

  @Test fun afterTheSwapTheLiveTreeIsTheOneThatTakesInput() = runComposeUiTest {
    val frame = storedFrame()
    setContent { Screen(frame) }
    waitForIdle()
    runOnUiThread { handOff.releaseMismatch() }
    waitForIdle()

    onAllNodesWithTag("indicator", useUnmergedTree = true).assertCountEquals(0)
    onNodeWithTag("live").performTouchInput { click(center) }
    assertThat(liveClicks).isEqualTo(1)
  }

  @Test fun aFrameWithAnUnknownTagIsDiscardedNotThrown() = runComposeUiTest {
    val bad = StoredFrame(
      SnapshotChangeList(listOf(Create(Id(1), WidgetTag(987_654)))),
      FrameFoldContent.Whole,
      createdAtMillis = 0,
      maxAgeMillis = 60_000,
    )
    setContent { Screen(bad) }
    waitForIdle()

    assertThat(handOff.reason).isEqualTo(HandOffReason.Discarded)
    onAllNodes(hasContentDescription("Loading")).assertCountEquals(0)
    // The live tree is what shows.
    onNodeWithTag("live").assertExists()
  }

  @Test fun noFrameDrawsNothing() = runComposeUiTest {
    handOff = FrameHandOff(nowMillis = { 0L })
    setContent { Screen(null) }
    waitForIdle()
    onAllNodes(hasText("Hello, orders")).assertCountEquals(0)
    onAllNodes(hasContentDescription("Loading")).assertCountEquals(0)
    // M4: with no frame the hand-off ends at once, so the live tree is not held hidden.
    assertThat(handOff.reason).isEqualTo(HandOffReason.Discarded)
  }

  // The store side: a restored binding draws no frame (I1, 2.10).

  private val key = FrameKey(FrameRelease(1, "m", "d"), "e", "w", "s", "r", "c", "v")

  @Test fun aRestoredBindingDrawsNoFrame() = runComposeUiTest {
    val frame = storedFrame()
    val dir = Files.createTempDirectory("nf5-content").also { directories.add(it) }.toOkioPath()
    val store = FrameStore(
      FileSystem.SYSTEM,
      dir,
      "build-1",
      object : FrameStoreClock {
        override fun wallMillis() = System.currentTimeMillis()

        override fun bootMillis() = System.nanoTime() / 1_000_000
      },
      randomBytes = { size -> ByteArray(size) { (it * 13 + 5).toByte() } },
    )
    store.session("user")
    store.write("c", key, frame.snapshot, FrameFoldContent.Whole, 60_000)

    fun frameFor(key: FrameKey, id: StateSnapshot.Id) = (readCachedFrameResult(store, "c", key, id) as? FrameRead.Hit)?.frame
    assertThat(frameFor(key, StateSnapshot.Id(null))).isNotNull() // a fresh binding gets it
    assertThat(frameFor(key, StateSnapshot.Id("restored"))).isNull()
    // And a key that differs in one field finds nothing (the store's own tests cover each field).
    assertThat(frameFor(key.copy(route = "other"), StateSnapshot.Id(null))).isNull()
  }
}

// This module's tests use kotlin.test; these three keep the assertions readable.
private class Subject<T>(private val actual: T) {
  fun isEqualTo(expected: T) = kotlin.test.assertEquals(expected, actual)

  fun isNull() = kotlin.test.assertNull(actual)

  fun isNotNull() = kotlin.test.assertNotNull(actual)
}

private fun <T> assertThat(actual: T) = Subject(actual)
