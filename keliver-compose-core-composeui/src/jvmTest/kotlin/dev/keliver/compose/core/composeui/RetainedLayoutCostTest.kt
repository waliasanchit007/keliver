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

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * NF5 B4b: what the container costs an ordinary screen (no reveal anywhere): its compositions, layout passes, the entries it
 * measures and places, and the frames its reveal loop asks for. Layouts, measured, placed and frames were recorded on the
 * container BEFORE B4b's drawing and are pinned here unchanged: an app without reveals pays nothing for them. The
 * compositions are pinned as B4b's review found them. After the work no frame is pending: more frames change nothing.
 */
@OptIn(ExperimentalTestApi::class)
class RetainedLayoutCostTest {
  /** The cost, then more frames with nothing to do: no frame was pending, so none of the counts moves. */
  private fun ComposeUiTest.costAfterIdle(host: DrawHost): List<Int> {
    val c = host.container.counts
    waitForIdle()
    val cost = listOf(c.compositions, c.layouts, c.measured, c.placed, c.framesAsked)
    mainClock.autoAdvance = false
    repeat(10) { mainClock.advanceTimeByFrame() }
    assertEquals(cost, listOf(c.compositions, c.layouts, c.measured, c.placed, c.framesAsked), "frames after idle change nothing: none was pending")
    return cost
  }

  @Test
  fun aGuestThatDeclaresNoStatePaysTheSameLayoutAsBefore() = runComposeUiTest {
    val host = DrawHost()
    host.addEntry("list")
    host.content("list", 1, "list")
    host.addEntry("detail")
    host.content("detail", 1, "detail 0")
    startHost(host)
    repeat(5) { n -> batch { host.probes.getValue("detail").text = "detail ${n + 1}" } }
    val cost = costAfterIdle(host)
    println("COST legacy compositions/layouts/measured/placed/frames=$cost")
    assertEquals(EXPECT_LEGACY, cost)
  }

  @Test
  fun aGuestWithKindsAndAPreparedEntryPaysTheSameLayoutAsBefore() = runComposeUiTest {
    val host = DrawHost()
    host.addEntry("list", ENTRY_STATE_SHOWN, 1)
    host.content("list", 1, "list 0")
    startHost(host)
    batch {
      host.addEntry("shell", ENTRY_STATE_PREPARED, 1)
      host.content("shell", 1, "shell")
    }
    repeat(5) { n -> batch { host.probes.getValue("list").text = "list ${n + 1}" } }
    val cost = costAfterIdle(host)
    println("COST states compositions/layouts/measured/placed/frames=$cost")
    assertEquals(EXPECT_STATES, cost)
  }

  /** With the host's lifecycle provided explicitly (what a host does): the same costs, and no frame for it while idle. */
  @Test
  fun anOrdinaryScreenWithTheHostsLifecycleProvidedPaysTheSame() = runComposeUiTest {
    val host = DrawHost()
    host.addEntry("list", ENTRY_STATE_SHOWN, 1)
    host.content("list", 1, "list 0")
    startHost(host) { inner -> CompositionLocalProvider(LocalLifecycleOwner provides TestLifecycle()) { inner() } }
    batch {
      host.addEntry("shell", ENTRY_STATE_PREPARED, 1)
      host.content("shell", 1, "shell")
    }
    repeat(5) { n -> batch { host.probes.getValue("list").text = "list ${n + 1}" } }
    val cost = costAfterIdle(host)
    println("COST states+lifecycle compositions/layouts/measured/placed/frames=$cost")
    assertEquals(EXPECT_STATES, cost)
  }

  /** B4e: a guest that cannot reveal pays what one that can does, for an ordinary screen (no keeper, no sentinel, no extra read). */
  @Test
  fun aGuestThatCannotRevealPaysTheSameForAnOrdinaryScreen() = runComposeUiTest {
    val host = DrawHost(handlesReveals = false)
    host.addEntry("list", ENTRY_STATE_SHOWN, 1)
    host.content("list", 1, "list 0")
    startHost(host)
    batch {
      host.addEntry("shell", ENTRY_STATE_PREPARED, 1)
      host.content("shell", 1, "shell")
    }
    repeat(5) { n -> batch { host.probes.getValue("list").text = "list ${n + 1}" } }
    assertEquals(EXPECT_STATES, costAfterIdle(host))
    assertEquals(null, host.container.focusKeeper)
  }

  /**
   * B4e: `revealing` is derived, so a reveal's frames in between recompose the container not at all: it is composed at the tap, at
   * the end, and once when the live region starts (the 500 ms flip), and in no other frame.
   */
  @Test
  fun aRevealRecomposesTheContainerOnlyWhenItsStateChanges() = runComposeUiTest {
    mainClock.autoAdvance = false
    val host = DrawHost()
    host.addEntry("list", ENTRY_STATE_SHOWN, 1)
    host.content("list", 1, "list")
    host.addEntry("detail", ENTRY_STATE_PREPARED, 1)
    host.content("detail", 1, "shell")
    startHost(host)
    val c = host.container.counts
    repeat(2) { mainClock.advanceTimeByFrame() }
    val before = c.compositions
    val tap = host.container.revealTap("detail", "detail")
    assertTrue(tap is RevealTap.Reveal)
    mainClock.advanceTimeByFrame()
    val atTap = c.compositions - before
    host.now = 100
    repeat(5) { mainClock.advanceTimeByFrame() }
    val inBetween = c.compositions - before - atTap
    host.now = 600
    repeat(3) { mainClock.advanceTimeByFrame() }
    val liveRegion = c.compositions - before - atTap - inBetween
    repeat(5) { mainClock.advanceTimeByFrame() }
    val stillInert = c.compositions - before - atTap - inBetween - liveRegion
    println("COST reveal compositions atTap/inBetween/liveRegion/stillInert=$atTap/$inBetween/$liveRegion/$stillInert")
    assertEquals(listOf(1, 0, 1, 0), listOf(atTap, inBetween, liveRegion, stillInert))
  }

  private companion object {
    // compositions, layouts, measured, placed, framesAsked
    val EXPECT_LEGACY = listOf(1, 1, 1, 1, 0)
    val EXPECT_STATES = listOf(2, 2, 3, 2, 0)
  }
}
