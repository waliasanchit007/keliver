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
@file:OptIn(ExperimentalTestApi::class, ExperimentalKeliverHostFeaturesApi::class, ExperimentalKeliverNavApi::class)
@file:Suppress("DEPRECATION")

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.core.modifier.ExtraPlatformCommands
import dev.keliver.compose.foundation.clickable
import dev.keliver.compose.foundation.focusable as guestFocusable
import dev.keliver.compose.foundation.layout.Box as GuestBox
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.size as guestSize
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.compose.ui.focus.FocusRequester as GuestFocusRequester
import dev.keliver.compose.ui.focus.focusRequester as guestFocusRequester
import dev.keliver.compose.ui.focus.onFocusChanged as guestOnFocusChanged
import dev.keliver.compose.ui.hapticfeedback.HapticFeedbackType as GuestHapticType
import dev.keliver.compose.ui.platform.LocalFocusManager as GuestLocalFocusManager
import dev.keliver.compose.ui.platform.LocalHapticFeedback as GuestLocalHapticFeedback
import dev.keliver.compose.ui.platform.LocalSoftwareKeyboardController as GuestLocalKeyboard
import dev.keliver.compose.ui.platform.LocalUriHandler as GuestLocalUriHandler
import dev.keliver.compose.ui.unit.dp as guestDp
import dev.keliver.nav.ExperimentalKeliverNavApi
import dev.keliver.nav.KeliverNavPreparation
import dev.keliver.nav.KeliverNavPreparedStack
import dev.keliver.nav.KeliverNavRetainedStack
import dev.keliver.nav.KeliverNavRetention
import dev.keliver.nav.core.CoreKeliverNavFrame
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The guest's channels (the focus manager and the platform commands, design §45.8): commands sent before a widget carries
 * them wait; each runs once on the host however the carrier moves; a screen the user does not see sends nothing.
 */
class PlatformChannelTest {
  private val log = mutableListOf<String>()
  private var focused = false

  private val keyboard = object : SoftwareKeyboardController {
    override fun show() {
      log += "keyboard show"
    }

    override fun hide() {
      log += "keyboard hide"
    }
  }
  private val haptics = object : HapticFeedback {
    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
      log += "haptic"
    }
  }
  private val uris = object : UriHandler {
    override fun openUri(uri: String) {
      log += "open $uri"
    }
  }
  private val focusManager = object : FocusManager {
    override fun clearFocus(force: Boolean) {
      log += "clearFocus"
    }

    override fun moveFocus(focusDirection: FocusDirection): Boolean {
      log += "moveFocus"
      return true
    }
  }

  @AfterTest fun forget() {
    ChannelLedger.reset()
  }

  private fun ComposeUiTest.sync(host: GuestOnHost) {
    repeat(6) {
      Snapshot.sendApplyNotifications()
      host.pump()
      waitForIdle()
    }
  }

  @Composable
  private fun HostLocals(content: @Composable () -> Unit) {
    CompositionLocalProvider(
      LocalSoftwareKeyboardController provides keyboard,
      LocalHapticFeedback provides haptics,
      LocalUriHandler provides uris,
      LocalFocusManager provides focusManager,
      content = content,
    )
  }

  private fun ComposeUiTest.start(tap: EventTap? = null, guest: @Composable () -> Unit): GuestOnHost {
    val host = guestOnHost(tap) {
      CompositionLocalProvider(LocalHostFeatures provides setOf(KeliverHostFeatures.FOCUS_1)) { guest() }
    }
    setContent { HostLocals { Box(Modifier.size(300.dp)) { host.root.Render(null) } } }
    sync(host)
    return host
  }

  private fun capture(block: () -> Unit): String {
    val old = System.out
    val buffer = ByteArrayOutputStream()
    System.setOut(PrintStream(buffer, true))
    try {
      block()
    } finally {
      System.setOut(old)
    }
    return buffer.toString()
  }

  @Composable
  private fun FirstFrame() {
    val requester = remember { GuestFocusRequester() }
    val keyboard = GuestLocalKeyboard.current
    val uri = GuestLocalUriHandler.current
    val manager = GuestLocalFocusManager.current
    LaunchedEffect(Unit) {
      requester.requestFocus()
      keyboard?.show()
      uri.openUri("https://example.com/first")
      manager.clearFocus()
    }
    GuestBox(
      GuestModifier.guestSize(40.guestDp).guestFocusRequester(requester)
        .guestOnFocusChanged { if (it.isFocused) focused = true }.guestFocusable(),
    )
  }

  @Test fun aLaunchedEffectsFirstFrameCommandsRunInOrder() = runComposeUiTest {
    val host = start { FirstFrame() }
    assertTrue(focused, "requestFocus ran")
    assertEquals(listOf("keyboard show", "open https://example.com/first"), log.filter { it != "clearFocus" })
    assertEquals(1, log.count { it == "clearFocus" }, "$log")
    host.close()
  }

  /** The same lines in real Compose, under the same recording locals. */
  @Test fun realComposeRunsTheSameFirstFrameLines() = runComposeUiTest {
    setContent {
      HostLocals {
        val requester = remember { FocusRequester() }
        val keyboard = LocalSoftwareKeyboardController.current
        val uri = LocalUriHandler.current
        val manager = LocalFocusManager.current
        LaunchedEffect(Unit) {
          requester.requestFocus()
          keyboard?.show()
          uri.openUri("https://example.com/first")
          manager.clearFocus()
        }
        Box(Modifier.size(40.dp).focusRequester(requester).onFocusChanged { if (it.isFocused) focused = true }.focusable())
      }
    }
    waitForIdle()
    assertTrue(focused)
    assertEquals(listOf("keyboard show", "open https://example.com/first", "clearFocus"), log)
  }

  @Test fun moreCommandsThanTheQueueHoldsAreReportedAndTheRestRun() = runComposeUiTest {
    var host: GuestOnHost? = null
    val said = capture {
      host = start {
        val haptic = GuestLocalHapticFeedback.current
        LaunchedEffect(Unit) { repeat(70) { haptic.performHapticFeedback(GuestHapticType.Confirm) } }
        Text("x")
      }
    }
    assertEquals(64, log.count { it == "haptic" })
    assertEquals(1, Regex("already waiting").findAll(said).count(), said)
    host!!.close()
  }

  @Test fun aHiddenScreensHeldCommandsDoNotBlockTheVisibleOne() = runComposeUiTest {
    val host = start {
      KeliverNavRetainedStack(keys, KeliverNavRetention(CoreKeliverNavFrame)) {
        if (it == "home") {
          val haptic = GuestLocalHapticFeedback.current
          LaunchedEffect(tick) { if (tick > 0) repeat(70) { haptic.performHapticFeedback(GuestHapticType.Confirm) } }
          Text("home screen")
        } else {
          val uri = GuestLocalUriHandler.current
          Text("open", modifier = GuestModifier.clickable { uri.openUri("https://example.com/visible") })
        }
      }
    }
    keys = listOf("home", "detail")
    sync(host)
    tick++
    sync(host)
    onNodeWithText("open").performClick()
    sync(host)
    assertEquals(listOf("open https://example.com/visible"), log.filter { it != "clearFocus" })
    host.close()
  }

  private var leftBuzzer by mutableStateOf(false)

  /** The carrier's chain holds the channel's element only while the channel is held. */
  private fun GuestOnHost.carries(): Boolean {
    var found = false
    root.widgets.single().modifier.forEach { if (it is ExtraPlatformCommands) found = true }
    return found
  }

  @Test fun theChannelIsReleasedOnDrainAndNoWidgetPaysAfterwards() = runComposeUiTest {
    val tap = EventTap()
    val host = start(tap) {
      Column {
        if (leftBuzzer) {
          Text("done")
        } else {
          val haptic = GuestLocalHapticFeedback.current
          Text("buzz", modifier = GuestModifier.clickable { haptic.performHapticFeedback(GuestHapticType.Confirm) })
        }
      }
    }
    assertTrue(host.carries())
    onNodeWithText("buzz").performClick()
    // "Haptic, then close": the screen that asked for the local leaves before the host's answer arrives.
    tap.hold = true
    sync(host)
    leftBuzzer = true
    sync(host)
    assertTrue(host.carries(), "a command is still unacknowledged")
    tap.release()
    sync(host)
    assertTrue(!host.carries(), "released once drained")
    assertEquals(1, log.count { it == "haptic" })
    host.close()
  }

  private var step by mutableIntStateOf(0)

  @Composable
  private fun Switching() {
    val haptic = GuestLocalHapticFeedback.current
    // A different root widget on each step, so the widget carrying the channel changes.
    if (step % 2 == 0) {
      Column {
        Text(
          "buzz",
          modifier = GuestModifier.clickable {
            haptic.performHapticFeedback(GuestHapticType.Confirm)
            step++
          },
        )
      }
    } else {
      GuestBox {
        Text(
          "buzz",
          modifier = GuestModifier.clickable {
            haptic.performHapticFeedback(GuestHapticType.Confirm)
            step++
          },
        )
      }
    }
  }

  @Test fun aCommandThatMeetsACarrierChangeIsNeitherLostNorRunTwice() = runComposeUiTest {
    val host = start { Switching() }
    repeat(3) {
      onNodeWithText("buzz").performClick()
      sync(host)
    }
    assertEquals(3, log.count { it == "haptic" }, "$log")
    host.close()
  }

  @Test fun aCommandTheHostRanButTheGuestHasNotHeardOfIsNotRunAgainByTheNextCarrier() = runComposeUiTest {
    val tap = EventTap()
    val host = start(tap) { Switching() }
    onNodeWithText("buzz").performClick()
    // The click was delivered; the acknowledgement is held, as while the guest is busy.
    tap.hold = true
    sync(host)
    assertEquals(1, log.count { it == "haptic" })
    // The carrier changes while the command is still unacknowledged, so the new one is sent it again.
    step++
    sync(host)
    step++
    sync(host)
    assertEquals(1, log.count { it == "haptic" }, "$log")
    tap.release()
    sync(host)
    assertEquals(1, log.count { it == "haptic" }, "$log")
    host.close()
  }

  private var firstShown by mutableStateOf(true)
  private var asks by mutableStateOf(false)
  private var buzzes by mutableIntStateOf(0)
  private var clicks = 0
  private val requester = GuestFocusRequester()

  /** A screen that asks for a channel, and emits no widget. */
  @Composable
  private fun Asks() {
    val haptic = GuestLocalHapticFeedback.current
    LaunchedEffect(buzzes) { repeat(buzzes) { haptic.performHapticFeedback(GuestHapticType.Confirm) } }
  }

  /** "first" watches the composition's channels; nothing of "second" changes when it leaves. */
  @Composable
  private fun TwoWidgets() {
    if (firstShown) Text("first")
    GuestBox(
      GuestModifier.guestSize(40.guestDp).guestFocusRequester(requester).guestOnFocusChanged { if (it.isFocused) focused = true }
        .guestFocusable().clickable { clicks++ },
    ) { Text("second") }
    if (asks) Asks()
  }

  @Test fun aChannelAskedForAfterTheWatcherLeftIsCarried() = runComposeUiTest {
    val host = start { TwoWidgets() }
    firstShown = false
    sync(host)
    // Nobody is subscribed now: "second" was composed while "first" watched, and has not run since.
    buzzes = 1
    asks = true
    sync(host)
    assertEquals(listOf("haptic"), log.filter { it != "clearFocus" })
    host.close()
  }

  @Test fun nothingIsLostWhenTheCarrierLeaves() = runComposeUiTest {
    asks = true
    val host = start { TwoWidgets() }
    // In one snapshot: the carrier leaves, a haptic is asked for, and focus is asked for of a widget that stays.
    Snapshot.withMutableSnapshot {
      firstShown = false
      buzzes = 1
    }
    requester.requestFocus()
    sync(host)
    assertEquals(listOf("haptic"), log.filter { it != "clearFocus" })
    assertTrue(focused, "the focus request ran")
    onNodeWithText("second").performClick()
    sync(host)
    assertEquals(1, clicks, "and the click reaches the widget that took over")
    host.close()
  }

  /** The second guest's channel is its own: the first guest's widgets, which asked for none, neither carry it nor run again. */
  @Test fun eachCompositionHasItsOwnWatcher() = runComposeUiTest {
    val quiet = guestOnHost(null) {
      Column { Text("quiet") }
    }
    val host = start {
      if (firstShown) Text("first")
      Text("second")
      Asks()
    }
    repeat(3) { quiet.pump() }
    val sent = quiet.wire.size
    firstShown = false
    buzzes = 1
    sync(host)
    repeat(3) { quiet.pump() }
    assertEquals(listOf("haptic"), log.filter { it != "clearFocus" })
    assertEquals(sent, quiet.wire.size, "the other guest sent nothing")
    assertTrue(!quiet.carries())
    quiet.close()
    host.close()
  }

  private var keys by mutableStateOf(listOf("home"))
  private var tick by mutableIntStateOf(0)

  @Composable
  private fun Home() {
    val haptic = GuestLocalHapticFeedback.current
    LaunchedEffect(tick) { if (tick > 0) haptic.performHapticFeedback(GuestHapticType.Confirm) }
    Text(
      "go",
      modifier = GuestModifier.clickable {
        haptic.performHapticFeedback(GuestHapticType.Confirm)
        keys = listOf("home", "detail")
      },
    )
  }

  @Composable
  private fun Detail() {
    val haptic = GuestLocalHapticFeedback.current
    val keyboard = GuestLocalKeyboard.current
    val requester = remember { GuestFocusRequester() }
    LaunchedEffect(Unit) {
      haptic.performHapticFeedback(GuestHapticType.Confirm)
      keyboard?.show()
      requester.requestFocus()
    }
    Column {
      Text("detail screen")
      GuestBox(
        GuestModifier.guestSize(40.guestDp).guestFocusRequester(requester)
          .guestOnFocusChanged { if (it.isFocused) focused = true }.guestFocusable(),
      )
    }
  }

  @Test fun hapticThenNavigateFromAVisibleScreenStillRuns() = runComposeUiTest {
    val host = start {
      KeliverNavRetainedStack(keys, KeliverNavRetention(CoreKeliverNavFrame)) { if (it == "home") Home() else Text("detail screen") }
    }
    onNodeWithText("go").performClick()
    sync(host)
    // The container itself clears the focus of the entry it hides.
    assertEquals(listOf("haptic"), log.filter { it != "clearFocus" })
    host.close()
  }

  @Test fun hapticThenReplaceTheScreenWithOneThatUsesNoLocalStillRuns() = runComposeUiTest {
    val host = start { if (keys.size == 1) Home() else Text("detail screen") }
    onNodeWithText("go").performClick()
    sync(host)
    assertEquals(listOf("haptic"), log.filter { it != "clearFocus" })
    host.close()
  }

  @Test fun aScreenRetainedBehindAnotherSendsNothingUntilItIsShownAgain() = runComposeUiTest {
    val host = start {
      KeliverNavRetainedStack(keys, KeliverNavRetention(CoreKeliverNavFrame)) { if (it == "home") Home() else Text("detail screen") }
    }
    keys = listOf("home", "detail")
    sync(host)
    tick++
    sync(host)
    assertEquals(emptyList(), log.filter { it != "clearFocus" }, "hidden")
    keys = listOf("home")
    sync(host)
    assertEquals(listOf("haptic"), log.filter { it != "clearFocus" }, "shown again")
    host.close()
  }

  private val preparation = KeliverNavPreparation<String>()

  @Composable
  private fun Prepared() {
    KeliverNavPreparedStack(keys, preparation, CoreKeliverNavFrame) { if (it == "home") Text("home screen") else Detail() }
  }

  @Test fun aScreenPreparedOnTouchDownSendsNothingAndACancelDropsIt() = runComposeUiTest {
    val host = start { Prepared() }
    preparation.prepare("detail")
    sync(host)
    assertEquals(emptyList(), log, "prepared, not shown")
    assertTrue(!focused)
    preparation.cancel()
    sync(host)
    // A later screen's channel is not handed the cancelled visit's commands.
    preparation.prepare("detail")
    sync(host)
    keys = listOf("home", "detail")
    sync(host)
    assertEquals(listOf("haptic", "keyboard show"), log.filter { it != "clearFocus" }, "only the second visit's commands")
    assertTrue(focused, "its requestFocus ran once shown")
    host.close()
  }
}
