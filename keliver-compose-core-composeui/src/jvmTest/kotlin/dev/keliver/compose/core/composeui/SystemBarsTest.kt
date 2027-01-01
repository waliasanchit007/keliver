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
@file:OptIn(
  ExperimentalTestApi::class,
  ExperimentalKeliverHostFeaturesApi::class,
  ExperimentalKeliverNavApi::class,
  KeliverExperimentalApi::class,
  KeliverFrameWidgetApi::class,
  KeliverNavTestingApi::class,
)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverExperimentalApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.extras.SystemBarIcons
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.material3.MaterialTheme
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.darkColorScheme
import dev.keliver.compose.material3.lightColorScheme
import dev.keliver.compose.ui.graphics.Color as GuestColor
import dev.keliver.compose.ui.window.Dialog
import dev.keliver.nav.ExperimentalKeliverNavApi
import dev.keliver.nav.KeliverNavController
import dev.keliver.nav.KeliverNavEntryRetention
import dev.keliver.nav.KeliverNavHost
import dev.keliver.nav.KeliverNavKind
import dev.keliver.nav.KeliverNavKinds
import dev.keliver.nav.KeliverNavPrepare
import dev.keliver.nav.KeliverNavRetainedStack
import dev.keliver.nav.KeliverNavRetention
import dev.keliver.nav.KeliverNavTestingApi
import dev.keliver.nav.LocalKeliverNavEntryLoopContext
import dev.keliver.nav.core.CoreKeliverNavFrame
import dev.keliver.nav.rememberKeliverNavController
import dev.keliver.widget.KeliverFrameWidgetApi
import dev.keliver.widget.compose.LocalContentShown
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What a guest says about the system bars' icons, and what its host reads: `SystemBarIcons`, and without it the guest's own theme. */
class SystemBarsTest {
  private lateinit var bars: GuestSystemBars
  private var contentShown by mutableStateOf(true)
  private var guestThere by mutableStateOf(true)
  private var keys by mutableStateOf(listOf("home"))
  private var on by mutableStateOf(true)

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

  private fun ComposeUiTest.start(
    features: Set<String> = setOf(KeliverHostFeatures.SYSTEM_BARS_1),
    guest: @Composable () -> Unit,
  ): GuestOnHost {
    val host = guestOnHost { CompositionLocalProvider(LocalHostFeatures provides features) { guest() } }
    setContent {
      GuestSystemBars { said ->
        bars = said
        CompositionLocalProvider(LocalContentShown provides contentShown) {
          Box(Modifier.size(300.dp)) { if (guestThere) host.root.Render(null) }
        }
      }
    }
    sync(host)
    return host
  }

  private fun saysBars(status: Boolean?, navigation: Boolean?, why: String = "") =
    assertEquals(status to navigation, bars.darkStatusBarIcons to bars.darkNavigationBarIcons, why)

  @Test fun aGuestThatSaysNothingLeavesTheIconsToTheHost() = runComposeUiTest {
    val host = start { Text("plain") }
    saysBars(null, null)
    assertEquals(null, bars.background)
    host.close()
  }

  @Test fun theGuestsOwnThemeDecidesWithoutACall() = runComposeUiTest {
    val host = start(features = emptySet()) {
      MaterialTheme(if (on) lightColorScheme(background = GuestColor.White) else darkColorScheme(background = GuestColor.Black)) { Text("themed") }
    }
    saysBars(true, true, "a light page has dark icons")
    assertEquals(Color.White, bars.background)
    on = false
    sync(host)
    saysBars(false, false, "a dark page has light icons")
    assertEquals(Color.Black, bars.background)
    host.close()
  }

  @Test fun aThemeInsideTheThemeIsNotThePages() = runComposeUiTest {
    val host = start {
      MaterialTheme(lightColorScheme(background = GuestColor.White)) {
        Column {
          Text("page")
          MaterialTheme(darkColorScheme(background = GuestColor.Black)) { Text("a dark card") }
        }
      }
    }
    saysBars(true, true)
    host.close()
  }

  @Test fun aDialogsThemeIsNotThePages() = runComposeUiTest {
    val host = start {
      Text("page")
      if (on) Dialog(onDismissRequest = {}) { MaterialTheme(darkColorScheme(background = GuestColor.Black)) { Text("dialog") } }
    }
    saysBars(null, null)
    host.close()
  }

  /** The dark header in a light theme. Each bar is asked for alone, and the other keeps the theme's answer. */
  @Test fun theCallWinsOverTheThemeAndEndsWithTheScreen() = runComposeUiTest {
    val host = start {
      MaterialTheme(lightColorScheme(background = GuestColor.White)) {
        if (on) SystemBarIcons(darkStatusBarIcons = false)
        Text("dark header")
      }
    }
    saysBars(false, true)
    on = false
    sync(host)
    saysBars(true, true)
    host.close()
  }

  @Test fun theCallFollowsItsValue() = runComposeUiTest {
    val host = start {
      SystemBarIcons(darkStatusBarIcons = on, darkNavigationBarIcons = !on)
      Text("scrolls")
    }
    saysBars(true, false)
    on = false
    sync(host)
    saysBars(false, true)
    host.close()
  }

  /** The app says one thing around everything, a screen another, and the screen says nothing about the navigation bar. */
  @Test fun theInnerCallWinsBarByBar() = runComposeUiTest {
    val host = start {
      SystemBarIcons(darkStatusBarIcons = true, darkNavigationBarIcons = true)
      if (on) SystemBarIcons(darkStatusBarIcons = false)
      Text("x")
    }
    saysBars(false, true)
    on = false
    sync(host)
    saysBars(true, true)
    host.close()
  }

  @Test fun aRetainedStackSaysWhatTheScreenOnTopAsksForAndTheOneBeneathAgainAfterABack() = runComposeUiTest {
    val host = start {
      KeliverNavRetainedStack(keys, KeliverNavRetention(CoreKeliverNavFrame)) {
        when (it) {
          "home" -> SystemBarIcons(darkStatusBarIcons = true)
          "detail" -> SystemBarIcons(darkStatusBarIcons = false)
        }
        Text(it)
      }
    }
    saysBars(true, null)
    keys = listOf("home", "detail")
    sync(host)
    saysBars(false, null, "the pushed screen")
    keys = listOf("home", "detail", "silent")
    sync(host)
    saysBars(null, null, "a covered screen asks for nothing")
    keys = listOf("home")
    sync(host)
    saysBars(true, null, "back")
    host.close()
  }

  @Test fun aRetainedStackSaysTheThemeOfTheScreenOnTop() = runComposeUiTest {
    val host = start {
      KeliverNavRetainedStack(keys, KeliverNavRetention(CoreKeliverNavFrame)) {
        MaterialTheme(if (it == "home") lightColorScheme(background = GuestColor.White) else darkColorScheme(background = GuestColor.Black)) { Text(it) }
      }
    }
    saysBars(true, true)
    keys = listOf("home", "detail")
    sync(host)
    saysBars(false, false)
    keys = listOf("home")
    sync(host)
    saysBars(true, true)
    host.close()
  }

  /** Beneath a cached first frame, or beneath the app it replaces, a guest does not decide yet. */
  @Test fun contentThatIsNotOnShowSaysNothing() = runComposeUiTest {
    contentShown = false
    val host = start {
      MaterialTheme(darkColorScheme(background = GuestColor.Black)) {
        SystemBarIcons(darkStatusBarIcons = true)
        Text("new")
      }
    }
    saysBars(null, null)
    contentShown = true
    sync(host)
    saysBars(true, false)
    host.close()
  }

  /** A guest that is gone (its code was replaced) cannot take its request back. */
  @Test fun whatAGoneGuestAskedForIsForgotten() = runComposeUiTest {
    val host = start {
      SystemBarIcons(darkStatusBarIcons = false)
      Text("x")
    }
    saysBars(false, null)
    guestThere = false
    sync(host)
    mainClock.advanceTimeBy(1_000)
    waitForIdle()
    saysBars(null, null)
    host.close()
  }

  /** A heavy page takes longer than the wait for a channel that only moves. The guest does not say it again. */
  @Test fun aScreenThatIsBackAfterALongWhileHasItsIcons() = runComposeUiTest {
    val host = start {
      SystemBarIcons(darkStatusBarIcons = false)
      Text("x")
    }
    guestThere = false
    sync(host)
    mainClock.advanceTimeBy(1_000)
    waitForIdle()
    saysBars(null, null)
    guestThere = true
    sync(host)
    saysBars(false, null)
    host.close()
  }

  @Test fun onlyAFewRequestsOfScreensThatAreNotThereAreKept() {
    val bars = GuestSystemBars()
    for (n in 1..50) {
      val channel = "c$n"
      bars.carried(channel)
      bars.ask(channel, darkStatus = true, darkNavigation = null)
      bars.left(channel)
      bars.setAside(bars.leftBehind)
    }
    assertEquals(null, bars.darkStatusBarIcons)
    assertEquals((43..50).map { "c$it" }, bars.kept)
    bars.carried("c50")
    assertEquals(true, bars.darkStatusBarIcons)
    // One that says nothing any more is not worth keeping.
    bars.ask("c50", darkStatus = null, darkNavigation = null)
    bars.left("c50")
    bars.setAside(bars.leftBehind)
    assertEquals((43..49).map { "c$it" }, bars.kept)
  }

  /** A colour that lets something through does not say what is behind the bars: its own luminance would be a guess. */
  @Test fun aThemeWithASeeThroughBackgroundSaysNothing() = runComposeUiTest {
    val host = start {
      MaterialTheme(lightColorScheme(background = if (on) GuestColor.Transparent else GuestColor(0x80000000))) { Text("x") }
    }
    saysBars(null, null)
    assertEquals(null, bars.background)
    on = false
    sync(host)
    saysBars(null, null)
    assertEquals(null, bars.background)
    host.close()
  }

  /**
   * A screen that was prepared (`KeliverNavKind`) is a composition of its own, so it has a channel of its own. The app's call around it and
   * the screen's answer together, bar by bar, and the app's call stays the outer one when it changes.
   */
  @Test fun aPreparedScreenAndTheCallAroundItAnswerBarByBar() = runComposeUiTest {
    val host = KindGuestHost()
    val kind = KeliverNavKind.simple<RevealRoute, RevealRoute.Detail>("detail", { it as? RevealRoute.Detail }) {
      SystemBarIcons(darkStatusBarIcons = false)
      Text("detail")
    }
    kind.noteRevealMark()
    lateinit var nav: KeliverNavController<RevealRoute>
    host.setContent {
      nav = rememberKeliverNavController(RevealRoute.List)
      CompositionLocalProvider(
        LocalHostFeatures provides setOf(
          KeliverHostFeatures.SYSTEM_BARS_1,
          KeliverHostFeatures.NAV_RETAINED_CONTAINER_1,
          KeliverHostFeatures.NAV_RETAINED_CONTAINER_2,
        ),
        LocalKeliverNavEntryLoopContext provides host::entryContext,
      ) {
        SystemBarIcons(darkStatusBarIcons = true, darkNavigationBarIcons = on)
        KeliverNavHost(nav, KeliverNavRetention(CoreKeliverNavFrame, 2), { KeliverNavEntryRetention.Retain }, KeliverNavKinds(kind)) {
          if (it is RevealRoute.Detail) kind.Destination(it) else Text("list")
        }
        KeliverNavPrepare(nav, kind)
      }
    }
    setContent {
      GuestSystemBars { said ->
        bars = said
        Box(Modifier.size(300.dp)) { host.root.Render(null) }
      }
    }
    fun settle() = repeat(8) {
      host.pump()
      waitForIdle()
      host.entryClocks.toList().forEach {
        host.pump(it)
        waitForIdle()
      }
    }
    settle()
    saysBars(true, true, "the list")
    nav.navigate(RevealRoute.Detail(1))
    settle()
    assertEquals(2, bars.kept.size, "two compositions, two channels")
    saysBars(false, true, "the prepared screen, and the app's call for the other bar")
    on = false
    settle()
    saysBars(false, false, "the app's call changed: it is still the outer one")
    nav.pop()
    settle()
    saysBars(true, false, "back")
    host.close()
  }

  /** A 0.5.0 host reads member 6 as an unknown command, so a guest must never send it there; it says so once. */
  @Test fun aHostWithoutTheFeatureIsSentNothingAndTheGuestSaysSoOnce() = runComposeUiTest {
    lateinit var host: GuestOnHost
    val out = System.out
    val buffer = ByteArrayOutputStream()
    System.setOut(PrintStream(buffer, true))
    try {
      host = start(features = setOf(KeliverHostFeatures.FOCUS_1)) {
        SystemBarIcons(darkStatusBarIcons = on)
        SystemBarIcons(darkNavigationBarIcons = on)
        Text("x")
      }
      on = false
      sync(host)
    } finally {
      System.setOut(out)
    }
    saysBars(null, null)
    val said = buffer.toString().lines().filter { "SystemBarIcons" in it }
    assertEquals(1, said.size, "$said")
    assertTrue(KeliverHostFeatures.SYSTEM_BARS_1 in said.single())
    assertFalse(host.wire.any { "\"status\"" in it }, "${host.wire}")
    host.close()
  }

  /** A host of this library that does not follow the guest (an app that turned it off) takes the command and answers it. */
  @Test fun aHostThatDoesNotAskIsNotTroubledByTheCall() = runComposeUiTest {
    val host = guestOnHost {
      CompositionLocalProvider(LocalHostFeatures provides setOf(KeliverHostFeatures.SYSTEM_BARS_1)) {
        SystemBarIcons(darkStatusBarIcons = false)
        Text("x")
      }
    }
    setContent { Box(Modifier.size(300.dp)) { host.root.Render(null) } }
    sync(host)
    val sent = host.wire.size
    repeat(3) { host.pump() }
    assertEquals(sent, host.wire.size, "nothing is sent again")
    host.close()
  }
}
