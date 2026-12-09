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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.animation.animateColorAsState
import dev.keliver.compose.animation.core.AnimatedReadLog
import dev.keliver.compose.animation.core.AnimationMismatches
import dev.keliver.compose.animation.core.LinearEasing
import dev.keliver.compose.animation.core.RepeatMode
import dev.keliver.compose.animation.core.animateDpAsState
import dev.keliver.compose.animation.core.animateFloat
import dev.keliver.compose.animation.core.animateFloatAsState
import dev.keliver.compose.animation.core.infiniteRepeatable
import dev.keliver.compose.animation.core.rememberInfiniteTransition
import dev.keliver.compose.animation.core.tween
import dev.keliver.compose.animation.core.updateTransition
import dev.keliver.compose.core.composeui.samples.guest.AnimatedPanel as GuestAnimatedPanel
import dev.keliver.compose.foundation.background as guestBackground
import dev.keliver.compose.foundation.layout.Box as GuestBox
import dev.keliver.compose.foundation.layout.Column as GuestColumn
import dev.keliver.compose.foundation.layout.padding as guestPadding
import dev.keliver.compose.foundation.layout.size as guestSize
import dev.keliver.compose.material3.Text as GuestText
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.compose.ui.draw.alpha as guestAlpha
import dev.keliver.compose.ui.draw.scale as guestScale
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.dp as guestDp
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The read log (Q3, MS4-20a) and MS4-21's untracked animated-value audit on it, in a real composition:
 * the guest's `animate*AsState` and the generated stubs that consume its reads, through the real
 * protocol into core's host renderers, which point the guest's [AnimationMismatches] at the host's
 * mismatch channel ([GeneratedMismatches], as RecordedDraw.kt does for the replay's unknown commands).
 * The guest declares the host feature `keliver.animationAudit@1`, as a debug host would.
 */
class AnimationAuditTest {
  /** What reached the host's mismatch channel. */
  private val reported = mutableListOf<String>()

  /** What the guest reported before the host had pointed its sink at the host's channel. */
  private val beforeTheHost = mutableListOf<String>()
  private val hostSink = GeneratedMismatches.sink
  private val guestSink = AnimationMismatches.sink

  @BeforeTest fun capture() {
    // The read log is one object per process: an earlier test's last pass is ended (and audited) by the
    // first read or match of a new snapshot. End it here, into a discarded sink.
    AnimationMismatches.sink = {}
    AnimatedReadLog.consume(0f)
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

  /**
   * The audit's reports on either channel. A read no stub consumes in the guest's FIRST composition is
   * reported by the first frame's audit, before the host has rendered, and the host points the guest's
   * channel at its own only where it renders an animated parameter (Animation.kt): the cases below that
   * check the audit, not its routing, count both.
   */
  private fun allAudits() = audits() + beforeTheHost.filter { "animated value" in it }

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
  @Test fun theAnimatedPanelReportsNoUntrackedValueAndOnlyTheOpenAdvisory() = runComposeUiTest {
    val expanded = mutableStateOf(false)
    val host = start { GuestAnimatedPanel(expanded.value) }
    flip(host, expanded, true, false, true)
    assertTrue(host.wire.any { "\"param\":\"alpha\"" in it }, "animated references travelled")
    assertEquals(emptyList(), audits(), "nothing about an untracked value")
    // MS4-20d: the panel has three animated values, first composed in one pass: past the open audit's two, so that
    // one advisory, once, on the guest's own sink (not the host's channel: it is about the guest's cost).
    assertEquals(1, beforeTheHost.size, beforeTheHost.toString())
    assertTrue("more than 2 animated values" in beforeTheHost[0] && "first composed in one composition pass" in beforeTheHost[0], beforeTheHost[0])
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

  /** MS4-20b: a transition's value read early and kept never animates; the audit says nothing for a read outside composition (N4), as for animate*AsState's. */
  @Test fun aTransitionValueReadInASideEffectAndKeptDoesNotAnimate() = runComposeUiTest {
    val expanded = mutableStateOf(false)
    val host = start { KeptTransitionPanel(expanded.value) }
    flip(host, expanded, true, false, true)
    assertTrue(host.wire.none { "\"param\":\"alpha\"" in it }, "the kept value never animates: ${host.wire}")
  }

  /** MS4-20b: a transition's value in arithmetic is reported, as an animate*AsState value is (the report names the call it wraps). */
  @Test fun aTransitionValueInArithmeticIsReported() = runComposeUiTest {
    val expanded = mutableStateOf(false)
    val host = start { TransitionArithmeticPanel(expanded.value) }
    flip(host, expanded, true, false, true)
    val out = allAudits()
    assertEquals(1, out.size, out.toString())
    assertTrue("'fade'" in out[0], out[0])
  }

  /** MS4-20b: an infinite transition's value is the host's; its guest read (the initial value) in arithmetic is reported. */
  @Test fun anInfiniteTransitionValueInArithmeticIsReported() = runComposeUiTest {
    val expanded = mutableStateOf(false)
    val host = start { InfiniteArithmeticPanel() }
    flip(host, expanded, true)
    val out = allAudits()
    assertEquals(1, out.size, out.toString())
    assertTrue("'pulse'" in out[0], out[0])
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

  /**
   * The bug tagging had: `if (fade == 0f)` read `Float.MIN_VALUE` for a target of 0f, so the guest took
   * the other branch. Read exactly, the branch is Compose's; the Box's own read still animates.
   */
  @Test fun aGuestBranchOnZeroIsTakenAsInCompose() = runComposeUiTest {
    val expanded = mutableStateOf(false)
    val host = start(features = emptySet()) { ZeroPanel(expanded.value) }
    onNodeWithText("hidden").assertExists()
    assertTrue(host.wire.none { "\"label\":\"zero\"" in it }, "no Box, no animated alpha yet")
    flip(host, expanded, true)
    onNodeWithText("hidden").assertDoesNotExist()
    assertTrue(host.wire.any { "\"param\":\"alpha\"" in it && "\"label\":\"zero\"" in it }, host.wire.toString())
  }

  /** Two animated values with equal targets, each read by its own stub, travel with their own references. */
  @Test fun twoAnimatedValuesWithEqualTargetsEachKeepTheirReference() = runComposeUiTest {
    val expanded = mutableStateOf(false)
    val host = start { EqualTargetsPanel(expanded.value) }
    val before = host.wire.size
    flip(host, expanded, true)
    val after = host.wire.drop(before).joinToString("\n")
    assertTrue("\"label\":\"first\"" in after && "\"label\":\"second\"" in after, after)
    assertEquals(emptyList(), audits())
  }

  /** `Text(color = tint)` does not animate: the read reaches no animated parameter, and is reported once. */
  @Test fun aReadPassedToAParameterThatDoesNotAnimateIsReported() = runComposeUiTest {
    val expanded = mutableStateOf(false)
    val host = start { TextColorPanel(expanded.value) }
    flip(host, expanded, true, false)
    val out = allAudits()
    assertEquals(1, out.size, out.toString())
    assertTrue("'tint'" in out[0] && "animateColorAsState" in out[0] && "never reached" in out[0], out[0])
  }

  /**
   * Q3's trade-off: a value read outside the pass that uses it (here after composition, in a SideEffect,
   * the apply phase) and kept has no read to match, so it does not animate. The audit looks only at reads
   * made in a composition pass (N4), so this miss is silent: pinned as it is.
   */
  @Test fun aValueReadInASideEffectAndKeptDoesNotAnimateAndIsNotReported() = runComposeUiTest {
    val expanded = mutableStateOf(false)
    val host = start { KeptPanel(expanded.value) }
    flip(host, expanded, true, false, true)
    assertTrue(host.wire.none { "\"param\":\"alpha\"" in it }, "the kept value never animates: ${host.wire}")
    assertEquals(emptyList(), allAudits())
  }

  /** N4: an effect body that reads the value in the frame after a new target reports nothing. */
  @Test fun aLaunchedEffectReadingTheValueAfterANewTargetIsNotReported() = runComposeUiTest {
    val expanded = mutableStateOf(false)
    val host = start { EffectPanel(expanded.value) }
    flip(host, expanded, true, false, true)
    assertEquals(emptyList(), allAudits())
  }

  /**
   * N2: a modifier of the same kind inserted ahead of an animated one takes the animated one's group
   * (the host matches same-kind elements in order), so `inset` starts a fresh animation at its target:
   * a jump. Pins today's behaviour (docs/GATE_B_RESULTS.md names the limit and the way out).
   */
  @Test fun aSameKindElementInsertedAheadTakesTheAnimatedOnesGroup() = runComposeUiTest {
    val selected = mutableStateOf(false)
    val host = start(features = emptySet()) { SelectablePadding(selected.value) }
    mainClock.autoAdvance = false
    val rest = firstColoredX()
    selected.value = true
    frame(host, 3)
    val early = firstColoredX()
    mainClock.advanceTimeBy(1_000)
    val settled = firstColoredX()
    assertTrue(settled > rest, "padded: $rest -> $settled")
    assertEquals(settled, early, "it jumped: no animation in the first frames")
  }

  /** N1: `press` uses the default spec and `fade` an explicit one; the press scale still animates. */
  @Test fun aReferenceThatSwitchesBetweenTheDefaultAndAnExplicitSpecStillAnimates() = runComposeUiTest {
    val pressed = mutableStateOf(false)
    val host = start(features = emptySet()) { PressableDefaultSpecScreen(pressed.value) }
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

  /** L5: with the audit on, the branch idiom is reported (its read reaches no parameter): on collapse the Box vanishes at once. */
  @Test fun aGuestBranchOnZeroIsReportedWithTheAudit() = runComposeUiTest {
    val expanded = mutableStateOf(false)
    val host = start { ZeroPanel(expanded.value) }
    flip(host, expanded, true, false)
    val out = allAudits()
    assertEquals(1, out.size, out.toString())
    assertTrue("'zero'" in out[0], out[0])
  }

  /**
   * L5, N6: without the feature the guest asks for no frame for the audit (its clock has no awaiter);
   * the control, the same panel with the feature on, does (the audit's `withFrameNanos` after a new target).
   * Both start collapsed (nothing reported yet), so the call site is still audited when the target changes.
   */
  @Test fun withoutTheFeatureTheGuestAsksForNoExtraFrame() = runComposeUiTest {
    val expanded = mutableStateOf(false)
    val off = start(features = emptySet()) { CrossfadePanel(expanded.value) }
    val on = start { CrossfadePanel(expanded.value) }
    expanded.value = true
    Snapshot.sendApplyNotifications()
    off.pump()
    on.pump()
    assertTrue(on.clock.hasAwaiters, "control: with the feature the guest asks for the audit's frame")
    assertEquals(false, off.clock.hasAwaiters, "no audit frame without the feature")
  }

  // H1 and H2 of #380's review, frame by frame in a real composition (the host's clock stopped).

  private fun ComposeUiTest.frame(host: GuestOnHost, count: Int = 1) = repeat(count) {
    Snapshot.sendApplyNotifications()
    host.pump()
    mainClock.advanceTimeByFrame()
  }

  /** How far the pixel at (10, 10) is from the background: grows with the box's alpha. */
  private fun ComposeUiTest.intensity(): Float {
    val map = onRoot().captureToImage().toPixelMap()
    val p = map[10, 10]
    val bg = map[190, 230]
    return abs(p.alpha - bg.alpha) + abs(p.red - bg.red) + abs(p.green - bg.green) + abs(p.blue - bg.blue)
  }

  /** The first pixel of the row at y = 50 that is not background: the box's left edge. */
  private fun ComposeUiTest.firstColoredX(): Int {
    val map = onRoot().captureToImage().toPixelMap()
    val bg = map[190, 230]
    return (0 until 150).first { map[it, 50] != bg }
  }

  /** How many pixels of the row at y = 50 are not background: the box's width. */
  private fun ComposeUiTest.rowCoverage(): Int {
    val map = onRoot().captureToImage().toPixelMap()
    val bg = map[190, 230]
    return (0 until 150).count { map[it, 50] != bg }
  }

  /**
   * H1: Banner recomposes alone (its own state), in a pass with no read of `fade`, so its stub sends the
   * value with no reference. The host keeps the animation: in progress it goes on, and the next target animates.
   */
  @Test fun aChildThatRecomposesAloneKeepsItsAnimationAndTheNextTargetAnimates() = runComposeUiTest {
    val expanded = mutableStateOf(false)
    val pressed = mutableStateOf(false)
    val tick = mutableStateOf(0)
    val host = start { BannerScreen(expanded.value, pressed, tick) }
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

    // At rest: it recomposes alone again, and nothing moves.
    pressed.value = false
    frame(host, 2)
    assertEquals(high, intensity(), 0.001f)

    // The next target animates, frame by frame.
    expanded.value = false
    frame(host, 4)
    val first = intensity()
    frame(host, 3)
    val second = intensity()
    assertTrue(low < second && second < first && first < high, "frame by frame: $low $second $first $high")
    assertEquals(emptyList(), allAudits(), "and the audit has nothing to report")
  }

  /** M1: a parent that recomposes for an unrelated reason re-reads `fade` past the skipped Banner: not reported. */
  @Test fun aParentRecomposingPastASkippedChildIsNotReported() = runComposeUiTest {
    val expanded = mutableStateOf(false)
    val pressed = mutableStateOf(false)
    val tick = mutableStateOf(0)
    val host = start { BannerScreen(expanded.value, pressed, tick) }
    flip(host, expanded, true)
    repeat(3) {
      tick.value++
      settle(host)
    }
    assertEquals(emptyList(), allAudits())
  }

  /**
   * H2: `PressableCard(alpha = fade, scale = press)` with `fade` resting at 1f and `press` at 1f: the log
   * matches `alpha` to press's read and `scale` to fade's. On press, scale's reference changes id; the host
   * keeps the parameter's animation (it did not animate: the key changed and the value jumped).
   */
  @Test fun aReferenceThatChangesIdOnTheSameParameterStillAnimates() = runComposeUiTest {
    val pressed = mutableStateOf(false)
    val host = start(features = emptySet()) { PressableScreen(pressed.value) }
    mainClock.autoAdvance = false
    val rest = rowCoverage()
    pressed.value = true
    frame(host, 3)
    val mid = rowCoverage()
    mainClock.advanceTimeBy(1_000)
    val pressedWidth = rowCoverage()
    assertTrue(pressedWidth < mid && mid < rest, "the press scale animated: $rest $mid $pressedWidth")
    pressed.value = false
    frame(host, 3)
    val back = rowCoverage()
    assertTrue(pressedWidth < back && back < rest, "and so did the release: $pressedWidth $back $rest")
  }
}

/** `fade` read in the parent and passed down; the child recomposes on its own state. */
@Composable
private fun BannerScreen(expanded: Boolean, pressed: State<Boolean>, tick: State<Int>) {
  val fade by animateFloatAsState(if (expanded) 1f else 0.4f, tween(durationMillis = 400, easing = LinearEasing), label = "fade")
  val ticks = tick.value
  GuestColumn {
    Banner(fade, pressed)
    GuestText("ticks $ticks")
  }
}

@Composable
private fun Banner(alpha: Float, pressed: State<Boolean>) {
  val size = if (pressed.value) 56.guestDp else 48.guestDp
  GuestBox(GuestModifier.guestSize(size).guestAlpha(alpha).guestBackground(Color(0xFF6750A4)))
}

/** `fade` rests at 1f; `press` is 0.5f pressed, else 1f: equal targets at rest. */
@Composable
private fun PressableScreen(pressed: Boolean) {
  val fade by animateFloatAsState(1f, tween(durationMillis = 400, easing = LinearEasing), label = "fade")
  val press by animateFloatAsState(if (pressed) 0.5f else 1f, tween(durationMillis = 400, easing = LinearEasing), label = "press")
  PressableCard(alpha = fade, scale = press)
}

/** As [PressableScreen], with `press` on the default spec and `fade` on an explicit one (N1). */
@Composable
private fun PressableDefaultSpecScreen(pressed: Boolean) {
  val fade by animateFloatAsState(1f, tween(durationMillis = 300, easing = LinearEasing), label = "fade")
  val press by animateFloatAsState(if (pressed) 0.5f else 1f, label = "press")
  PressableCard(alpha = fade, scale = press)
}

/** The audit-visible effect: a LaunchedEffect reads the value in the frame after each new target. */
@Composable
private fun EffectPanel(expanded: Boolean) {
  val fade by animateFloatAsState(if (expanded) 1f else 0.4f, tween(durationMillis = 400, easing = LinearEasing), label = "fade")
  // No frame wait: it runs at once after the apply, inside the watch window (the audit's own effect
  // waits a frame and closes the window).
  LaunchedEffect(expanded) {
    @Suppress("UNUSED_VARIABLE")
    val seen = fade
  }
  GuestBox(GuestModifier.guestSize(48.guestDp).guestAlpha(fade).guestBackground(Color(0xFF6750A4)))
}

/** `inset` animates with `selected`; a padding of the same kind appears ahead of it when selected. */
@Composable
private fun SelectablePadding(selected: Boolean) {
  val inset by animateDpAsState(if (selected) 40.guestDp else 8.guestDp, tween(durationMillis = 400, easing = LinearEasing), label = "inset")
  GuestColumn {
    GuestBox(
      GuestModifier
        .then(if (selected) GuestModifier.guestPadding(2.guestDp) else GuestModifier)
        .guestPadding(inset)
        .guestSize(50.guestDp)
        .guestBackground(Color(0xFF6750A4)),
    )
  }
}

@Composable
private fun PressableCard(alpha: Float, scale: Float) {
  GuestColumn {
    GuestBox(GuestModifier.guestSize(100.guestDp).guestAlpha(alpha).guestScale(scale).guestBackground(Color(0xFF6750A4)))
  }
}

/** A branch on the exact target: hidden at 0f, an animated Box otherwise. */
@Composable
private fun ZeroPanel(expanded: Boolean) {
  val fade by animateFloatAsState(if (expanded) 1f else 0f, tween(durationMillis = 400, easing = LinearEasing), label = "zero")
  GuestColumn {
    if (fade == 0f) {
      GuestText("hidden")
    } else {
      GuestBox(GuestModifier.guestSize(48.guestDp).guestAlpha(fade).guestBackground(Color(0xFF6750A4)))
    }
  }
}

/** Two call sites animating to the same targets with different specs. */
@Composable
private fun EqualTargetsPanel(expanded: Boolean) {
  val first by animateFloatAsState(if (expanded) 1f else 0.4f, tween(durationMillis = 400, easing = LinearEasing), label = "first")
  val second by animateFloatAsState(if (expanded) 1f else 0.4f, tween(durationMillis = 200, easing = LinearEasing), label = "second")
  GuestColumn {
    GuestBox(GuestModifier.guestSize(48.guestDp).guestAlpha(first).guestBackground(Color(0xFF6750A4)))
    GuestBox(GuestModifier.guestSize(48.guestDp).guestAlpha(second).guestBackground(Color(0xFF7D5260)))
  }
}

/** An animated colour passed to a parameter the host does not animate. */
@Composable
private fun TextColorPanel(expanded: Boolean) {
  val tint by animateColorAsState(if (expanded) Color(0xFF6750A4) else Color(0xFF7D5260), tween(durationMillis = 400, easing = LinearEasing), label = "tint")
  GuestText("tinted", color = tint)
}

/** The value read after composition (a SideEffect), kept in state, and passed in the next pass. */
@Composable
private fun KeptPanel(expanded: Boolean) {
  val fade by animateFloatAsState(if (expanded) 1f else 0.4f, tween(durationMillis = 400, easing = LinearEasing), label = "kept")
  var kept by remember { mutableStateOf(0.4f) }
  SideEffect { kept = fade }
  GuestBox(GuestModifier.guestSize(48.guestDp).guestAlpha(kept).guestBackground(Color(0xFF6750A4)))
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

/** MS4-20b: a transition's value, read after composition (a SideEffect), kept, and passed in the next pass. */
@Composable
private fun KeptTransitionPanel(expanded: Boolean) {
  val transition = updateTransition(expanded, label = "t")
  val fade by transition.animateFloat(transitionSpec = { tween(400, easing = LinearEasing) }, label = "kept") { if (it) 1f else 0.4f }
  var kept by remember { mutableStateOf(0.4f) }
  SideEffect { kept = fade }
  GuestBox(GuestModifier.guestSize(48.guestDp).guestAlpha(kept).guestBackground(Color(0xFF6750A4)))
}

/** MS4-20b: a transition's value in arithmetic, which gives a plain value. */
@Composable
private fun TransitionArithmeticPanel(expanded: Boolean) {
  val transition = updateTransition(expanded, label = "t")
  val fade by transition.animateFloat(transitionSpec = { tween(400, easing = LinearEasing) }, label = "fade") { if (it) 1f else 0.4f }
  GuestBox(GuestModifier.guestSize(48.guestDp).guestAlpha(1f - fade).guestBackground(Color(0xFF6750A4)))
}

/** MS4-20b: an infinite transition's value (the initial one on the guest) in arithmetic. */
@Composable
private fun InfiniteArithmeticPanel() {
  val infinite = rememberInfiniteTransition(label = "pulse")
  val pulse by infinite.animateFloat(0.2f, 1f, infiniteRepeatable(tween(400, easing = LinearEasing), RepeatMode.Reverse), label = "pulse")
  GuestBox(GuestModifier.guestSize(48.guestDp).guestAlpha(pulse * 0.5f).guestBackground(Color(0xFF6750A4)))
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
