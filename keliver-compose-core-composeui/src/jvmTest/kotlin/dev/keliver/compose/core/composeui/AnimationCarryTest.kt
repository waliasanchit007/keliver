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
@file:OptIn(ExperimentalTestApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.animation.core.LinearEasing
import dev.keliver.compose.animation.core.animateFloatAsState
import dev.keliver.compose.animation.core.tween
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.layout.Box as GuestBox
import dev.keliver.compose.foundation.layout.Column as GuestColumn
import dev.keliver.compose.foundation.layout.size as guestSize
import dev.keliver.compose.material3.Text as GuestText
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.compose.ui.draw.alpha as guestAlpha
import dev.keliver.compose.ui.draw.scale as guestScale
import dev.keliver.compose.ui.graphics.Color as GuestColor
import dev.keliver.compose.ui.unit.dp as guestDp
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * #380's review, made on the prototype's host (it had the same hand-written `animated` and generated
 * element group as core; core's AnimationAuditTest holds the full set): H1 (a child that recomposes alone keeps its
 * animation), H2 (a reference that changes id on the same parameter keeps it) and N1 (a default
 * spec on one call site, an explicit one on the other), frame by frame with the host's clock stopped.
 */
class AnimationCarryTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  private fun ComposeUiTest.start(guest: @Composable () -> Unit): GuestOnHost {
    val host = guestOnHost { guest() }.also { hosts += it }
    setContent { Box(Modifier.size(200.dp, 240.dp)) { host.root.Render(null) } }
    repeat(4) {
      Snapshot.sendApplyNotifications()
      host.pump()
      waitForIdle()
    }
    return host
  }

  private fun ComposeUiTest.frame(host: GuestOnHost, count: Int = 1) = repeat(count) {
    Snapshot.sendApplyNotifications()
    host.pump()
    mainClock.advanceTimeByFrame()
  }

  private fun ComposeUiTest.intensity(): Float {
    val map = onRoot().captureToImage().toPixelMap()
    val p = map[10, 10]
    val bg = map[190, 230]
    return abs(p.alpha - bg.alpha) + abs(p.red - bg.red) + abs(p.green - bg.green) + abs(p.blue - bg.blue)
  }

  private fun ComposeUiTest.rowCoverage(): Int {
    val map = onRoot().captureToImage().toPixelMap()
    val bg = map[190, 230]
    return (0 until 150).count { map[it, 50] != bg }
  }

  @Test fun aChildThatRecomposesAloneKeepsItsAnimationAndTheNextTargetAnimates() = runComposeUiTest {
    val expanded = mutableStateOf(false)
    val pressed = mutableStateOf(false)
    val host = start { BannerScreen(expanded.value, pressed) }
    mainClock.autoAdvance = false
    val low = intensity()

    expanded.value = true
    frame(host, 4)
    val mid = intensity()
    pressed.value = true // Banner recomposes alone, mid-animation
    frame(host)
    val afterPress = intensity()
    mainClock.advanceTimeBy(1_000)
    val high = intensity()
    assertTrue(low < mid && mid < high, "animating: $low $mid $high")
    assertTrue(afterPress >= mid && afterPress < high, "the animation went on, did not jump: mid $mid after $afterPress high $high")

    pressed.value = false
    frame(host, 2)
    assertEquals(high, intensity(), 0.001f)

    expanded.value = false
    frame(host, 4)
    val first = intensity()
    frame(host, 3)
    val second = intensity()
    assertTrue(low < second && second < first && first < high, "frame by frame: $low $second $first $high")
  }

  @Test fun aReferenceThatChangesIdOnTheSameParameterStillAnimates() = runComposeUiTest {
    pressTest { pressed -> PressableScreen(pressed, defaultSpecForPress = false) }
  }

  @Test fun aReferenceThatSwitchesBetweenTheDefaultAndAnExplicitSpecStillAnimates() = runComposeUiTest {
    pressTest { pressed -> PressableScreen(pressed, defaultSpecForPress = true) }
  }

  private fun ComposeUiTest.pressTest(screen: @Composable (Boolean) -> Unit) {
    val pressed = mutableStateOf(false)
    val host = start { screen(pressed.value) }
    mainClock.autoAdvance = false
    val rest = rowCoverage()
    pressed.value = true
    frame(host, 3)
    val mid = rowCoverage()
    mainClock.advanceTimeBy(2_000)
    val pressedWidth = rowCoverage()
    assertTrue(pressedWidth < mid && mid < rest, "the press scale animated: $rest $mid $pressedWidth")
    pressed.value = false
    frame(host, 3)
    val back = rowCoverage()
    assertTrue(pressedWidth < back && back < rest, "and so did the release: $pressedWidth $back $rest")
  }
}

@Composable
private fun BannerScreen(expanded: Boolean, pressed: State<Boolean>) {
  val fade by animateFloatAsState(if (expanded) 1f else 0.4f, tween(durationMillis = 400, easing = LinearEasing), label = "fade")
  GuestColumn {
    Banner(fade, pressed)
    GuestText("banner")
  }
}

@Composable
private fun Banner(alpha: Float, pressed: State<Boolean>) {
  val size = if (pressed.value) 56.guestDp else 48.guestDp
  GuestBox(GuestModifier.guestSize(size).guestAlpha(alpha).background(GuestColor(0xFF6750A4)))
}

/** `fade` rests at 1f; `press` is 0.5f pressed, else 1f: equal targets at rest. */
@Composable
private fun PressableScreen(pressed: Boolean, defaultSpecForPress: Boolean) {
  val fade by animateFloatAsState(1f, tween(durationMillis = 300, easing = LinearEasing), label = "fade")
  val press = if (defaultSpecForPress) {
    animateFloatAsState(if (pressed) 0.5f else 1f, label = "press")
  } else {
    animateFloatAsState(if (pressed) 0.5f else 1f, tween(durationMillis = 400, easing = LinearEasing), label = "press")
  }
  PressableCard(alpha = fade, scale = press.value)
}

@Composable
private fun PressableCard(alpha: Float, scale: Float) {
  GuestColumn {
    GuestBox(GuestModifier.guestSize(100.guestDp).guestAlpha(alpha).guestScale(scale).background(GuestColor(0xFF6750A4)))
  }
}
