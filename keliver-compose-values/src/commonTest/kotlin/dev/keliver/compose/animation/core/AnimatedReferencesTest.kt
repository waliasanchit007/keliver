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
@file:OptIn(KeliverGeneratedApi::class)

package dev.keliver.compose.animation.core

import androidx.compose.runtime.snapshots.Snapshot
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.Dp
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlin.math.floor
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The guest's read log (Q3, MS4-20a; docs/GATE_B_RESULTS.md decision 2). Runs on the JVM, JS and wasm;
 * JS is where the guest runs (QuickJS). A composition pass is a snapshot ([pass]), as the Recomposer
 * composes each composition in a snapshot of its own; a generated stub's match is
 * [AnimatedReadLog.consume], which `dev.keliver.compose.internal.animated` calls.
 */
class AnimatedReferencesTest {
  private val seen = ArrayList<String>()
  private val savedSink = AnimationMismatches.sink

  @BeforeTest fun capture() {
    AnimatedReadLog.flush()
    AnimationMismatches.reset()
    AnimationMismatches.sink = { seen += it }
  }

  @AfterTest fun restore() {
    AnimatedReadLog.flush()
    assertEquals(0, AnimatedReadLog.size)
    AnimationMismatches.sink = savedSink
    AnimationMismatches.reset()
  }

  /** One composition pass: the block runs in a snapshot of its own, as the Recomposer runs one. */
  private fun <R> pass(block: () -> R): R {
    val snapshot = Snapshot.takeMutableSnapshot()
    try {
      return snapshot.enter(block)
    } finally {
      snapshot.dispose()
    }
  }

  /** What the audit reported once the passes so far have ended. */
  private fun reports(): List<String> {
    AnimatedReadLog.flush()
    return seen.toList()
  }

  private fun <T> ReadHandle<T>.labelled(label: String?, audit: Boolean) = apply {
    ref = AnimatedRef(id, null, null, label)
    this.audit = audit
  }

  private fun float(target: Float, label: String? = "alpha", audit: Boolean = true) = LoggedState(target, FloatReadHandle().labelled(label, audit))
  private fun dp(target: Dp, label: String? = "size", audit: Boolean = true) = LoggedState(target, DpReadHandle().labelled(label, audit))
  private fun color(target: Color, label: String? = "tint", audit: Boolean = true) = LoggedState(target, ColorReadHandle().labelled(label, audit))
  private val LoggedState<*>.id get() = handle.id

  // What a guest read IS: the exact target, so guest logic behaves as Compose's does at rest.

  /** The bug tagging had: `if (alpha == 0f)` and `== target` were false for as long as it was the target. */
  @Test fun aReadIsTheExactTarget() = pass {
    val zero = float(0f)
    assertTrue(zero.value == 0f)
    assertFalse(zero.value > 0f)
    assertEquals(0f.toBits(), zero.value.toBits())
    assertEquals((-0f).toBits(), float(-0f).value.toBits(), "-0f stays -0f")
    val r = float(-90f)
    assertTrue(r.value >= -90f)
    assertEquals(-3.0, floor(float(-3f).value.toDouble()))
    assertTrue(dp(16.dp).value == 16.dp)
    assertTrue(dp((-8).dp).value >= (-8).dp)
    val c = color(Color.Red).value
    assertTrue(c == Color.Red)
    val matched = when (c) {
      Color.Red -> "red"
      else -> "other"
    }
    assertEquals("red", matched)
    // Call sites that share a target all read it exactly (tagging gave the 1000th 1f + 1000 ULPs).
    assertTrue((1..1000).map { float(1f).value }.all { it == 1f })
    assertEquals(Float.MAX_VALUE.toBits(), float(Float.MAX_VALUE).value.toBits())
  }

  @Test fun ifAlphaIsZeroTheBranchIsTakenAndItsStubStillAnimates() = pass {
    val alpha = float(0f)
    // if (alpha == 0f) Hidden() else Box(Modifier.alpha(alpha))
    assertTrue(alpha.value == 0f, "the comparison sees the exact target")
    // Box(Modifier.alpha(alpha)): the delegate's read, then the stub's match.
    assertEquals(alpha.id, AnimatedReadLog.consume(alpha.value)?.id)
    assertNull(AnimatedReadLog.consume(-0f), "-0f is not a read of 0f")
  }

  // The stubs' matching.

  @Test fun aReadPassedToAnAnimatedParameterIsMatchedAndNothingIsReported() {
    val alpha = float(0.5f)
    val size = dp(16.dp)
    val tint = color(Color.reference("colorScheme.primary", 0.5f))
    pass {
      assertEquals(alpha.id, AnimatedReadLog.consume(alpha.value)?.id)
      assertEquals(size.id, AnimatedReadLog.consume(size.value)?.id)
      assertEquals(tint.id, AnimatedReadLog.consume(tint.value)?.id)
      assertNull(AnimatedReadLog.consume(0.25f), "a plain value matches no read")
      assertNull(AnimatedReadLog.consume(0.5f.let { Dp(it) }), "a Dp is not matched by a Float read")
    }
    assertEquals(emptyList(), reports())
  }

  @Test fun twoAnimatedValuesWithEqualTargetsReadByTwoStubs() {
    val a = float(1f, "a")
    val b = float(1f, "b")
    pass {
      // Box(Modifier.alpha(a)); Box(Modifier.alpha(b))
      assertEquals(a.id, AnimatedReadLog.consume(a.value)?.id)
      assertEquals(b.id, AnimatedReadLog.consume(b.value)?.id)
    }
    pass {
      // Modifier.size(width = w, height = h), equal targets: the arguments are read first to last,
      // and the generated stub matches its parameters last first (GeneratorTest), so each finds its own.
      val w = dp(48.dp, "w")
      val h = dp(48.dp, "h")
      val width = w.value
      val height = h.value
      assertEquals(h.id, AnimatedReadLog.consume(height)?.id)
      assertEquals(w.id, AnimatedReadLog.consume(width)?.id)
    }
    assertEquals(emptyList(), reports())
  }

  /** M1 of MS4-21's review: a value read once into a local and passed to two parameters animates at both. */
  @Test fun aValueReadIntoALocalAndPassedTwiceIsNotReported() {
    val alpha = float(0.4f)
    pass {
      val a = alpha.value
      assertEquals(alpha.id, AnimatedReadLog.consume(a)?.id)
      assertEquals(alpha.id, AnimatedReadLog.consume(a)?.id)
    }
    assertEquals(emptyList(), reports())
  }

  /** The log's false positive, pinned: a plain value equal to a read in the same pass is taken as animated. */
  @Test fun aPlainValueEqualToAReadInTheSamePassIsTakenAsAnimated() {
    val alpha = float(1f)
    pass {
      assertEquals(alpha.id, AnimatedReadLog.consume(alpha.value)?.id)
      assertEquals(alpha.id, AnimatedReadLog.consume(1f)?.id, "Modifier.alpha(1f) elsewhere in the pass")
    }
    pass {
      assertNull(AnimatedReadLog.consume(1f), "not in a pass without the read")
    }
  }

  // The audit (MS4-21's check, on the log): reads no stub consumed.

  @Test fun anArithmeticReadIsReported() {
    // 0.25f, not 0.5f: 1f - 0.5f is 0.5f, equal to the read, which the log takes as animated.
    val alpha = float(0.25f)
    pass {
      val untracked = 1f - alpha.value
      assertNull(AnimatedReadLog.consume(untracked))
    }
    val out = reports()
    assertEquals(1, out.size, out.toString())
    assertTrue("'alpha'" in out[0] && "1f - alpha" in out[0] && "animateFloatAsState" in out[0], out[0])
    // The causes, the parameters that do animate, and no request for a label (it has one).
    assertTrue("does not animate" in out[0] && "graphicsLayer" in out[0] && "Modifier.alpha" in out[0], out[0])
    assertTrue("earlier frame" in out[0] && "read once" in out[0] && "never reached" in out[0], out[0])
    assertTrue("label =" !in out[0], out[0])
  }

  /** A read passed to a parameter the host does not animate (`Text(color = c)`): no stub consumes it. */
  @Test fun aReadConsumedByANonAnimatedParameterIsReported() {
    val tint = color(Color.Blue)
    pass {
      val textColor = tint.value // Text(color = tint): a plain property, no match
      assertEquals(Color.Blue, textColor)
    }
    val out = reports()
    assertEquals(1, out.size, out.toString())
    assertTrue("animateColorAsState" in out[0] && "'tint'" in out[0] && "never reached" in out[0], out[0])
  }

  /** M1's crossfade: `alpha` reaches its parameter, `1f - alpha` does not. */
  @Test fun aCrossfadeIsReportedAlthoughOneReadReachesAParameter() {
    val fade = float(0.25f, "fade")
    pass {
      assertEquals(fade.id, AnimatedReadLog.consume(fade.value)?.id) // Modifier.alpha(fade)
      assertNull(AnimatedReadLog.consume(1f - fade.value)) // Modifier.alpha(1f - fade)
    }
    val out = reports()
    assertEquals(1, out.size, out.toString())
    assertTrue("'fade'" in out[0] && "read 2 times" in out[0] && "only once" in out[0], out[0])
  }

  /** Q3's trade-off: a value read in one pass and kept misses its stub in the next. */
  @Test fun aValueReadInAPassAndKeptMissesItsAnimationAndIsReportedOnce() {
    val alpha = float(0.75f)
    // Read in a composition pass (a slot's, say) and kept…
    val kept = pass { alpha.value }
    pass {
      // …and passed in the next composition pass: no read of it in this pass, so no animation.
      assertNull(AnimatedReadLog.consume(kept))
    }
    // Kept again on the next frames: still missing, and still reported only once.
    val keptAgain = pass { alpha.value }
    pass { assertNull(AnimatedReadLog.consume(keptAgain)) }
    val out = reports()
    assertEquals(1, out.size, out.toString())
    assertTrue("'alpha'" in out[0] && "earlier frame" in out[0] && "and kept" in out[0], out[0])
  }

  /** N4: reads in the global snapshot (an effect body, a callback) are not audited, even inside the watch window. */
  @Test fun aReadInTheGlobalSnapshotIsNotAudited() {
    val alpha = float(0.75f) // a new call site: watched
    assertTrue(alpha.handle.watching)
    alpha.value // an onClick or LaunchedEffect body: no pass, the global snapshot
    assertEquals(emptyList(), reports())
  }

  /** Frame boundaries: a read in frame N is not consumed in N+1, and the log does not grow across frames. */
  @Test fun aReadInOneFrameIsNotMatchedInTheNext() {
    val alpha = float(0.5f, audit = false)
    val size = dp(8.dp, audit = false)
    val value = pass { alpha.value.also { size.value } }
    assertEquals(2, AnimatedReadLog.size)
    pass {
      assertNull(AnimatedReadLog.consume(value), "frame N's read")
      assertEquals(0, AnimatedReadLog.size, "frame N's reads were dropped when frame N+1 began")
    }
    repeat(100) {
      pass {
        assertEquals(alpha.id, AnimatedReadLog.consume(alpha.value)?.id)
        size.value
        assertEquals(2, AnimatedReadLog.size)
      }
    }
    assertEquals(emptyList(), reports(), "no audit: nothing is reported")
  }

  /** A recomposition without a new target reads the same target, and its stub matches the same reference. */
  @Test fun aRecompositionWithoutANewTargetMatchesTheSameReference() {
    val alpha = float(0.5f)
    val first = pass { AnimatedReadLog.consume(alpha.value) }
    val again = pass { AnimatedReadLog.consume(alpha.value) }
    assertEquals(alpha.id, first?.id)
    assertEquals(first, again)
    // A new target: the same call site, its new value.
    alpha.set(0.9f)
    assertEquals(alpha.id, pass { AnimatedReadLog.consume(alpha.value) }?.id)
    assertEquals(emptyList(), reports())
  }

  /** L3: a call without a label is asked for one, so that call sites can be told apart. */
  @Test fun anUnlabelledCallIsAskedForALabel() {
    val size = dp(8.dp, label = null)
    pass { size.value }
    val out = reports()
    assertEquals(1, out.size, out.toString())
    assertTrue("animateDpAsState" in out[0] && "label = " in out[0], out[0])
  }

  @Test fun aValueNobodyReadsIsNotReported() {
    dp(8.dp, "pad")
    pass { }
    assertEquals(emptyList(), reports())
  }

  @Test fun withoutTheAuditNothingIsReported() {
    val alpha = float(0.5f, audit = false)
    pass { 1f - alpha.value }
    assertEquals(emptyList(), reports())
  }

  @Test fun aCallSiteIsReportedOnceAndAColorNamesItsFunction() {
    val tint = color(Color.Blue)
    pass { tint.value }
    pass { tint.value }
    tint.set(Color.Green)
    pass { tint.value }
    val out = reports()
    assertEquals(1, out.size, out.toString())
    assertTrue("animateColorAsState" in out[0], out[0])
  }

  /** The host gets these with no animation, as under tagging: they are read exactly and never logged. */
  @Test fun aTargetTheHostCannotAnimateToIsNeverLogged() = pass {
    for (t in listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) {
      val v = float(t).value
      assertEquals(t.toBits(), v.toBits(), "$t")
      assertNull(AnimatedReadLog.consume(v))
    }
    for (t in listOf(Dp.Unspecified, Dp.Infinity)) {
      assertEquals(t.value.toBits(), dp(t).value.value.toBits(), "$t")
    }
    assertEquals(Color.Unspecified, color(Color.Unspecified).value)
    assertEquals(0, AnimatedReadLog.size)
  }

  /** Reads outside composition share the global snapshot, which need not advance: the log stays bounded. */
  @Test fun readsOutsideCompositionAreBounded() {
    val alpha = float(0.5f, audit = false)
    repeat(AnimatedReadLog.CAPACITY * 2 + 3) { alpha.value }
    assertTrue(AnimatedReadLog.size <= AnimatedReadLog.CAPACITY, "${AnimatedReadLog.size}")
  }

  /** MS4-51's fallback evaluates a lambda for itself: its reads are exact and append nothing. */
  @Test fun unloggedReadsAppendNothing() = pass {
    val alpha = float(0.5f)
    assertEquals(0.5f, AnimatedReadLog.unlogged { alpha.value })
    assertEquals(0, AnimatedReadLog.size)
    assertNull(AnimatedReadLog.consume(0.5f))
    alpha.value
    assertEquals(1, AnimatedReadLog.size, "logging resumes after the block")
  }

  /** L2: a stub run inside `unlogged` takes nothing from the pass's reads, and the block is inline. */
  @Test fun aStubInsideUnloggedConsumesNothing() = pass {
    val alpha = float(0.5f)
    assertEquals(0.5f, alpha.value)
    assertNull(AnimatedReadLog.unlogged { AnimatedReadLog.consume(0.5f) })
    assertEquals(alpha.id, AnimatedReadLog.consume(0.5f)?.id, "the pass's read is still there, unconsumed")
  }

  // M1: the audit checks only the reads made while a new target is watched (a target to a frame later).

  /** A parent that recomposes for an unrelated reason re-reads the value; its skipped child consumes nothing. */
  @Test fun aReadOutsideTheWatchWindowIsDroppedUnreported() {
    val fade = float(0.4f, "fade")
    pass {
      assertEquals(fade.id, AnimatedReadLog.consume(fade.value)?.id)
    }
    fade.handle.watching = false // a frame after the new target
    pass { fade.value } // the parent recomposes; Banner(fade) is skipped, so nothing consumes the read
    pass { fade.value }
    assertEquals(emptyList(), reports())
  }

  @Test fun aNewTargetOpensTheWindowAgain() {
    val fade = float(0.4f, "fade")
    fade.handle.watching = false
    pass { fade.value }
    assertEquals(emptyList(), reports())
    fade.handle.watching = true // animatedReference does this when the target changes
    pass { fade.value }
    assertEquals(1, reports().size)
  }

  // L1, H2: the log's ambiguities, pinned.

  /** L1: a plain value that changes while the read's target does not is taken as animated in a pass that reads it. */
  @Test fun aPlainValueThatChangesWithTheSameTargetsIsTakenAsAnimated() {
    val animated = dp(100.dp, "width")
    pass {
      assertEquals(animated.id, AnimatedReadLog.consume(animated.value)?.id) // Box(Modifier.width(animatedWidth))
      assertEquals(animated.id, AnimatedReadLog.consume(100.dp)?.id, "Divider(Modifier.width(if (e) 200.dp else 100.dp)), e false")
      assertNull(AnimatedReadLog.consume(200.dp), "e true: no read of 200.dp")
    }
  }

  /** H2: values read as a, b and used in the same order swap references when their targets are equal. */
  @Test fun equalTargetsReadInOneOrderAndUsedInTheSameOrderSwapReferences() {
    val fade = float(1f, "fade")
    val press = float(1f, "press")
    pass {
      val a = fade.value
      val b = press.value
      // PressableCard(alpha = fade, scale = press): alpha takes the newest unconsumed read, press's.
      assertEquals(press.id, AnimatedReadLog.consume(a)?.id)
      assertEquals(fade.id, AnimatedReadLog.consume(b)?.id)
    }
  }

  // L4: the pass model's edges.

  /** A nested snapshot inside a pass ends it: the reads before it are dropped, so a stub after it misses. */
  @Test fun aNestedSnapshotInsideAPassEndsIt() {
    val alpha = float(0.5f, audit = false)
    pass {
      alpha.value
      assertEquals(1, AnimatedReadLog.size)
      val nested = Snapshot.takeMutableSnapshot() // nested in the pass's snapshot
      try {
        nested.enter { assertNull(AnimatedReadLog.consume(0.5f), "the pass ended: known limit") }
      } finally {
        nested.dispose()
      }
    }
  }

  /** Two compositions in one frame are two snapshots: each consumes its own reads. */
  @Test fun twoCompositionsInOneFrameEachConsumeTheirOwnReads() {
    val a = float(0.3f, "a")
    val b = float(0.3f, "b")
    assertEquals(a.id, pass { AnimatedReadLog.consume(a.value) }?.id)
    assertEquals(b.id, pass { AnimatedReadLog.consume(b.value) }?.id)
    assertEquals(emptyList(), reports())
  }

  /** Reaching the capacity inside a pass drops the earlier reads without reporting their missing stubs. */
  @Test fun theCapacityDropsReadsUnreported() {
    val alpha = float(0.5f, "alpha")
    pass { repeat(AnimatedReadLog.CAPACITY + 5) { alpha.value } }
    // The first CAPACITY reads were dropped unreported; the last 5 are the pass's, unconsumed.
    val out = reports()
    assertEquals(1, out.size, out.toString())
    assertTrue("read 5 times" in out[0], out[0])
  }

  // MS4-20d's dev-time audit: many animated values first composed in one pass.

  @Test fun moreThanTheThresholdOfNewCallSitesInOnePassIsReportedOnce() {
    val limit = AnimatedReadLog.openAuditThreshold
    pass { repeat(limit) { AnimatedReadLog.callSiteOpened() } }
    assertEquals(emptyList(), seen.toList(), "at the threshold: nothing")
    pass { repeat(limit + 1) { AnimatedReadLog.callSiteOpened() } }
    assertEquals(1, seen.size, seen.toString())
    assertTrue("more than $limit animated values" in seen[0], seen[0])
    // Further call sites in the same pass add nothing, and a later pass over the limit is the same message.
    pass { repeat(limit * 3) { AnimatedReadLog.callSiteOpened() } }
    assertEquals(1, seen.size)
  }

  @Test fun theOpenReportNamesTheFirstLabelledCallSites() {
    val limit = AnimatedReadLog.openAuditThreshold
    pass { repeat(limit + 1) { AnimatedReadLog.callSiteOpened("fade$it") } }
    assertEquals(1, seen.size, seen.toString())
    assertTrue("'fade0'" in seen[0] && "provisional" in seen[0] && "estimated" in seen[0], seen[0])
  }

  @Test fun theCountIsPerPassAndOnlyAFirstCompositionCounts() {
    val limit = AnimatedReadLog.openAuditThreshold
    repeat(limit) { pass { repeat(limit) { AnimatedReadLog.callSiteOpened() } } }
    assertEquals(emptyList(), seen.toList(), "many passes, each under the threshold")
    val state = float(0.5f)
    assertTrue(state.firstComposition())
    assertFalse(state.firstComposition(), "a recomposition is not a new call site")
  }

  // MS4-20d: a recomposition with the same arguments reuses the reference; a changed one rebuilds it.

  @Test fun aRecompositionWithAnUnchangedSpecReusesTheReference() {
    val handle = FloatReadHandle()
    // An inline `tween(300)` is a new instance on every pass, equal to the last.
    val first = handle.reference(tween<Float>(300), null, "fade", null, 0, 0)
    val again = handle.reference(tween<Float>(300), null, "fade", null, 0, 0)
    assertTrue(first === again, "the same AnimatedRef instance")
    assertEquals(1, handle.builds)
    assertEquals(AnimatedRef(handle.id, tween<Float>(300).wire, null, "fade"), first, "the wire is what an uncached build gives")
    // The function's own default (a null spec) is cached too.
    val d1 = handle.reference(null, 0.5f, null, null, 0, 0)
    val d2 = handle.reference(null, 0.5f, null, null, 0, 0)
    assertTrue(d1 === d2)
    assertEquals(2, handle.builds)
  }

  @Test fun aChangedSpecOrArgumentRebuildsTheReference() {
    val handle = FloatReadHandle()
    val base = handle.reference(tween<Float>(300), null, "fade", null, 0, 0)
    val changedSpec = handle.reference(tween<Float>(500), null, "fade", null, 0, 0)
    assertFalse(base === changedSpec)
    assertEquals(tween<Float>(500).wire, changedSpec.spec)
    val changedKind = handle.reference(spring<Float>(), null, "fade", null, 0, 0)
    assertEquals(spring<Float>().wire, changedKind.spec)
    val changedLabel = handle.reference(spring<Float>(), null, "fade2", null, 0, 0)
    assertEquals("fade2", changedLabel.label)
    val changedThreshold = handle.reference(spring<Float>(), 0.5f, "fade2", null, 0, 0)
    assertEquals(0.5f, changedThreshold.visibilityThreshold)
    val changedTransition = handle.reference(spring<Float>(), 0.5f, "fade2", null, 3, 0)
    assertEquals(3, changedTransition.transition)
    val changedSegment = handle.reference(spring<Float>(), 0.5f, "fade2", null, 3, 2)
    assertEquals(2, changedSegment.segment)
    val infinite = handle.reference(infiniteRepeatable<Float>(tween(300)), null, "fade2", 1f, 0, 0)
    assertEquals(1f, infinite.infiniteTo?.let { (it as kotlinx.serialization.json.JsonPrimitive).content.toFloat() })
    val infinite2 = handle.reference(infiniteRepeatable<Float>(tween(300)), null, "fade2", 2f, 0, 0)
    assertFalse(infinite === infinite2, "a changed end value")
    assertEquals(9, handle.builds)
    // The ids stay the call site's own.
    assertTrue(listOf(base, changedSpec, changedKind, infinite2).all { it.id == handle.id })
  }
}
