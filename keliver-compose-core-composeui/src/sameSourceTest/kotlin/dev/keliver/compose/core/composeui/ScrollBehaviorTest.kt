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

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import dev.keliver.compose.core.composeui.gestures.guest.EnterAlwaysBar as GuestEnterAlwaysBar
import dev.keliver.compose.core.composeui.gestures.guest.LargeCollapsingBar as GuestLargeCollapsingBar
import dev.keliver.compose.core.composeui.gestures.guest.MediumCollapsingBar as GuestMediumCollapsingBar
import dev.keliver.compose.core.composeui.gestures.guest.PinnedBar as GuestPinnedBar
import dev.keliver.compose.core.composeui.gestures.native.EnterAlwaysBar as NativeEnterAlwaysBar
import dev.keliver.compose.core.composeui.gestures.native.LargeCollapsingBar as NativeLargeCollapsingBar
import dev.keliver.compose.core.composeui.gestures.native.MediumCollapsingBar as NativeMediumCollapsingBar
import dev.keliver.compose.core.composeui.gestures.native.PinnedBar as NativePinnedBar
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * MS4-47 slice 2 (design §41): the top app bar scroll behaviours. Compose's canonical screen (`Scaffold` with
 * `Modifier.nestedScroll(scrollBehavior.nestedScrollConnection)`, a bar that takes the behaviour, a `LazyColumn`) is the same
 * source against native Compose and the guest: the parent's modifier composes BEFORE the bar registers the connection (the
 * observable registry resolves it late), a scroll collapses the bar on the host, and the collapse fraction the guest reads and
 * the pixels are native's at the top, mid-collapse and collapsed.
 */
@OptIn(ExperimentalTestApi::class)
class ScrollBehaviorTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  private fun ComposeUiTest.settle(host: GuestOnHost?) {
    repeat(4) {
      waitForIdle()
      host?.pump()
    }
    waitForIdle()
  }

  private fun ComposeUiTest.scrollBy(host: GuestOnHost?, dy: Float) {
    // The list is the node with a scroll action (as GestureStatesTest.scrollUp); slow, so the release has little velocity.
    onAllNodes(hasScrollAction()).onFirst().performTouchInput {
      swipe(Offset(centerX, height * 0.8f), Offset(centerX, height * 0.8f - dy), durationMillis = 1500)
    }
    settle(host)
  }

  private class Shot(val image: ImageBitmap, val fraction: Float)

  /** The screen at the top, after a short scroll (mid-collapse) and after a long one (collapsed). */
  private fun ComposeUiTest.positions(
    native: @Composable (onFraction: (Float) -> Unit) -> Unit,
    guest: @Composable (onFraction: (Float) -> Unit) -> Unit,
    production: Boolean,
  ): Pair<List<Shot>, List<Shot>> {
    var nativeFraction = -1f
    var guestFraction = -1f
    var showGuest by mutableStateOf(false)
    val host = guestOnHost(productionRoot = production) { guest { guestFraction = it } }.also { hosts += it }
    setContent {
      MaterialTheme {
        Box(Modifier.size(360.dp, 640.dp).testTag("slot")) {
          if (showGuest) {
            // Production's root is a ComposeWidgetChildren (TreehouseContent, CachedFrameContent), not core's ScopedChildren.
            if (production) host.productionRoot!!.Render() else host.root.Render(null)
          } else {
            native { nativeFraction = it }
          }
        }
      }
    }
    fun shot() = Shot(onNodeWithTag("slot").captureToImage(), if (showGuest) guestFraction else nativeFraction)
    settle(null)
    val nativeShots = mutableListOf(shot())
    scrollBy(null, 70f)
    nativeShots += shot()
    scrollBy(null, 400f)
    nativeShots += shot()
    showGuest = true
    settle(host)
    val guestShots = mutableListOf(shot())
    scrollBy(host, 70f)
    guestShots += shot()
    scrollBy(host, 400f)
    guestShots += shot()
    return nativeShots to guestShots
  }

  private val names = listOf("top", "mid", "collapsed")

  private fun ComposeUiTest.same(name: String, native: @Composable (onFraction: (Float) -> Unit) -> Unit, guest: @Composable (onFraction: (Float) -> Unit) -> Unit, collapses: Boolean, production: Boolean = false) {
    val reports = mutableListOf<String>()
    val oldSink = GeneratedMismatches.sink
    GeneratedMismatches.reset()
    GeneratedMismatches.sink = { reports += it }
    try {
      val (n, g) = positions(native, guest, production)
      for (i in 0..2) {
        saveImage("ms4-47/$name-${names[i]}-native.png", n[i].image)
        saveImage("ms4-47/$name-${names[i]}-guest.png", g[i].image)
        assertEquals(0, differingPixels(n[i].image, g[i].image, "ms4-47/$name-${names[i]}-diff.png"), "$name at ${names[i]}: pixels that differ between native Compose and the guest")
        // (+ 0f: native's collapsed fraction at the top is -0.0, which the guest's unreported seed 0.0 equals.)
        assertEquals(n[i].fraction + 0f, g[i].fraction + 0f, "$name at ${names[i]}: the fraction the guest reads is native's")
      }
      if (collapses) {
        assertTrue(n[1].fraction > 0f && n[1].fraction < 1f, "$name: mid-collapse is partway: ${n.map { it.fraction }}")
        assertTrue(n[2].fraction > 0.9f, "$name: collapsed: ${n[2].fraction}")
      }
      assertEquals(emptyList(), reports, "the connection resolved late without a report")
    } finally {
      GeneratedMismatches.sink = oldSink
      GeneratedMismatches.reset()
    }
  }

  @Test fun largeTopAppBarCollapsesLikeNative() = runComposeUiTest {
    same("large", { NativeLargeCollapsingBar(it) }, { GuestLargeCollapsingBar(it) }, collapses = true)
  }

  /** The H1 test of #433's review: production renders the root with a `ComposeWidgetChildren`, not core's `ScopedChildren`. */
  @Test fun largeTopAppBarCollapsesLikeNativeOnProductionsRoot() = runComposeUiTest {
    same("large-production", { NativeLargeCollapsingBar(it) }, { GuestLargeCollapsingBar(it) }, collapses = true, production = true)
  }

  @Test fun mediumTopAppBarCollapsesLikeNative() = runComposeUiTest {
    same("medium", { NativeMediumCollapsingBar(it) }, { GuestMediumCollapsingBar(it) }, collapses = true)
  }

  @Test fun enterAlwaysBarLeavesLikeNative() = runComposeUiTest {
    same("enter-always", { NativeEnterAlwaysBar(it) }, { GuestEnterAlwaysBar(it) }, collapses = true)
  }

  @Test fun pinnedBarStaysAndItsOverlapFollowsLikeNative() = runComposeUiTest {
    same("pinned", { NativePinnedBar(it) }, { GuestPinnedBar(it) }, collapses = false)
  }
}
