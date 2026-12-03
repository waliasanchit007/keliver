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
@file:OptIn(ExperimentalTestApi::class, ExperimentalKeliverHostFeaturesApi::class, KeliverGeneratedApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.animation.core.AnimationMismatches
import dev.keliver.compose.animation.core.LinearEasing
import dev.keliver.compose.animation.core.animateFloatAsState
import dev.keliver.compose.animation.core.tween
import dev.keliver.compose.core.composeui.samples.guest.AnimatedPanel as GuestAnimatedPanel
import dev.keliver.compose.foundation.background as guestBackground
import dev.keliver.compose.foundation.layout.Box as GuestBox
import dev.keliver.compose.foundation.layout.Column as GuestColumn
import dev.keliver.compose.foundation.layout.size as guestSize
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.compose.ui.draw.alpha as guestAlpha
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.dp as guestDp
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * MS4-21's untracked animated-value audit in a real composition: the guest's `animate*AsState` and the
 * generated stubs that consume its value, through the real protocol into core's host renderers, which
 * point the guest's [AnimationMismatches] at the host's mismatch channel ([GeneratedMismatches], as
 * RecordedDraw.kt does for the replay's unknown commands). The guest declares the host feature
 * `keliver.animationAudit@1`, as a debug host would.
 */
class AnimationAuditTest {
  /** What reached the host's mismatch channel. */
  private val reported = mutableListOf<String>()

  /** What the guest reported before the host had pointed its sink at the host's channel. */
  private val beforeTheHost = mutableListOf<String>()
  private val hostSink = GeneratedMismatches.sink
  private val guestSink = AnimationMismatches.sink

  @BeforeTest fun capture() {
    GeneratedMismatches.reset()
    AnimationMismatches.reset()
    GeneratedMismatches.sink = { reported += it }
    AnimationMismatches.sink = { beforeTheHost += it }
  }

  // A guest's recomposer would outlive its test: a later write to snapshot state its stubs read (a
  // guest publishing its FocusManager) has it wait for a frame no one sends, which a later test's
  // frame checks (RetainedHostBackTest's framesAsked) count as pending work.
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun restore() {
    hosts.forEach { it.close() }
    hosts.clear()
    GeneratedMismatches.sink = hostSink
    GeneratedMismatches.reset()
    AnimationMismatches.sink = guestSink
    AnimationMismatches.reset()
  }

  private fun audits() = reported.filter { "animated value" in it }

  private fun ComposeUiTest.start(
    features: Set<String> = setOf(KeliverHostFeatures.ANIMATION_AUDIT_1),
    guest: @Composable () -> Unit,
  ): GuestOnHost {
    val host = guestOnHost { CompositionLocalProvider(LocalHostFeatures provides features) { guest() } }.also { hosts += it }
    setContent {
      Box(Modifier.size(200.dp, 240.dp)) { host.root.Render(null) }
    }
    // The host renders the guest's first frame before the guest's next frame runs the first audit.
    waitForIdle()
    settle(host)
    return host
  }

  private fun ComposeUiTest.settle(host: GuestOnHost) {
    repeat(4) {
      Snapshot.sendApplyNotifications()
      host.pump()
      waitForIdle()
    }
  }

  private fun ComposeUiTest.flip(host: GuestOnHost, expanded: MutableState<Boolean>, vararg values: Boolean) {
    for (value in values) {
      expanded.value = value
      settle(host)
    }
  }

  /** Gate B-e's sample passes each animated value to an animated parameter as itself: nothing is reported. */
  @Test fun theAnimatedPanelExpandedAndCollapsedReportsNothing() = runComposeUiTest {
    val expanded = mutableStateOf(false)
    val host = start { GuestAnimatedPanel(expanded.value) }
    flip(host, expanded, true, false, true)
    assertTrue(host.wire.any { "\"param\":\"alpha\"" in it }, "animated references travelled")
    assertEquals(emptyList(), audits())
    assertEquals(emptyList(), beforeTheHost)
  }

  /** M1's crossfade: `alpha` reaches its parameter, `1f - alpha` does not. Reported once, to the host. */
  @Test fun aCrossfadeIsReportedOnceToTheHostsChannel() = runComposeUiTest {
    val expanded = mutableStateOf(false)
    val host = start { CrossfadePanel(expanded.value) }
    flip(host, expanded, true, false, true)
    val out = audits()
    assertEquals(1, out.size, out.toString())
    assertTrue("'fade'" in out[0] && "animateFloatAsState" in out[0] && "read 2 times" in out[0], out[0])
    assertEquals(emptyList(), beforeTheHost)
  }

  /** A value read once into a local and passed to two animated parameters is consumed twice: not reported. */
  @Test fun aValueReadIntoALocalAndPassedTwiceIsNotReported() = runComposeUiTest {
    val expanded = mutableStateOf(false)
    val host = start { TwicePanel(expanded.value) }
    flip(host, expanded, true, false)
    assertEquals(emptyList(), audits())
    assertEquals(emptyList(), beforeTheHost)
  }

  /** A host that does not declare the feature gets no audit (no extra frame, no report). */
  @Test fun withoutTheHostFeatureNothingIsAudited() = runComposeUiTest {
    val expanded = mutableStateOf(false)
    val host = start(features = emptySet()) { CrossfadePanel(expanded.value) }
    flip(host, expanded, true, false, true)
    assertEquals(emptyList(), audits())
    assertEquals(emptyList(), beforeTheHost)
  }
}

/**
 * A crossfade with one untracked half: `1f - fade` gives a plain value, so the second box shows its
 * target at once. The second box appears when expanded, after the host has rendered the first frame.
 */
@Composable
private fun CrossfadePanel(expanded: Boolean) {
  val fade by animateFloatAsState(if (expanded) 1f else 0f, tween(durationMillis = 400, easing = LinearEasing), label = "fade")
  GuestColumn {
    GuestBox(GuestModifier.guestSize(48.guestDp).guestAlpha(fade).guestBackground(Color(0xFF6750A4)))
    if (expanded) GuestBox(GuestModifier.guestSize(48.guestDp).guestAlpha(1f - fade).guestBackground(Color(0xFF7D5260)))
  }
}

/** One read into a local, passed to two animated parameters. */
@Composable
private fun TwicePanel(expanded: Boolean) {
  val fade by animateFloatAsState(if (expanded) 1f else 0.4f, tween(durationMillis = 400, easing = LinearEasing), label = "fade")
  val a = fade
  GuestColumn {
    GuestBox(GuestModifier.guestSize(48.guestDp).guestAlpha(a).guestBackground(Color(0xFF6750A4)))
    GuestBox(GuestModifier.guestSize(48.guestDp).guestAlpha(a).guestBackground(Color(0xFF7D5260)))
  }
}
