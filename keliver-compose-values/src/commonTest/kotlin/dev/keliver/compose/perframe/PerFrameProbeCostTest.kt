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

package dev.keliver.compose.perframe

import dev.keliver.compose.animation.core.AnimatedRef
import dev.keliver.compose.animation.core.AnimationMismatches
import dev.keliver.compose.animation.core.FloatReadHandle
import dev.keliver.compose.animation.core.LoggedState
import dev.keliver.compose.ui.unit.IntOffset
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.PerFrameComponent
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * MS4-51b (design §37.5): what the cost work must not change. The remembered forms ([FormMemo]) answer a lambda they have seen with
 * the form its full recognition gave, only after checking it against the lambda, and a lambda that differs where the check looks is
 * recognised in full; the cheaper arithmetic (the ULP read from the exponent bits) is the old arithmetic.
 */
class PerFrameProbeCostTest {
  @BeforeTest fun debugBuild() {
    PerFrameProbes.strictOverride = true
    PerFrameCache.clear()
    PerFrameBudget.reset()
  }

  @AfterTest fun followTheHost() {
    PerFrameProbes.strictOverride = null
    PerFrameProbes.pending.clear()
    PerFrameProbes.bypassMemo = false
    AnimationMismatches.sink = { println("keliver-compose: $it") }
    AnimationMismatches.reset()
  }

  private fun anim(target: Float, label: String? = null): LoggedState<Float> {
    val h = FloatReadHandle()
    h.ref = AnimatedRef(h.id, null, label = label)
    return LoggedState(target, h)
  }

  /** The distance to the next Float, as the code before §37.5 computed it. */
  private fun referenceUlp(v: Double): Double {
    val f = fr(abs(v))
    if (!f.isFinite()) return Double.POSITIVE_INFINITY
    return Float.fromBits(f.toRawBits() + 1).toDouble() - f.toDouble()
  }

  @Test fun theUlpFromTheExponentBitsIsTheOldUlp() {
    val random = Random(51)
    val values = ArrayList<Double>()
    values += listOf(0.0, -0.0, 1.0, -1.0, 0.5, 2.0, 3.0, 1e-30, 1e-40, 1e-45, 3.4e38, 3.4028235e38, 1e39, Double.POSITIVE_INFINITY, Double.NaN)
    for (e in -45..38) {
      val p = 10.0.let { b ->
        var r = 1.0
        repeat(abs(e)) { r *= b }
        if (e < 0) 1.0 / r else r
      }
      values += listOf(p, p * 1.5, p * 9.99, p * 0.99999994)
    }
    repeat(2000) { values += (random.nextDouble() - 0.5) * 2.0 * 1e6 }
    // Powers of two and their neighbours: where the exponent changes.
    for (e in 0..254) {
      val p = Float.fromBits(e shl 23).toDouble()
      values += listOf(p, p * 0.9999999, p * 1.0000001)
    }
    for (v in values) {
      val expected = referenceUlp(v)
      val actual = ulpOf(v)
      if (v.isNaN()) continue
      assertEquals(expected, actual, "ulpOf($v)")
    }
  }

  @Test fun aSecondOpenOfTheSameLambdaIsAnsweredFromTheRememberedFormWithTheSameForm() {
    val p = anim(0.8f, "p")
    val q = anim(0.6f, "q")
    val first = perFrameIntOffset("offset") { IntOffset((p.value * q.value * 120f).roundToInt(), 8) }
    val firstCalls = PerFrameProbeStats.lastCalls
    assertEquals(0, PerFrameProbeStats.memoHits)
    // A new lambda instance (a second open), the same code and captures.
    val second = perFrameIntOffset("offset") { IntOffset((p.value * q.value * 120f).roundToInt(), 8) }
    assertEquals(1, PerFrameProbeStats.memoHits)
    assertEquals(first.json, second.json, "the remembered form is the recognised one")
    assertTrue(PerFrameProbeStats.lastCalls * 5 < firstCalls, "a remembered form costs a fifth of the calls or less: ${PerFrameProbeStats.lastCalls} of $firstCalls")
  }

  @Test fun aRoundedOffsetOverOneValueAndALayerBlockAreRememberedToo() {
    val p = anim(0.8f, "p")
    val a = perFrameIntOffset("offset") { IntOffset((p.value * 120f).roundToInt(), 8) }
    val b = perFrameIntOffset("offset") { IntOffset((p.value * 120f).roundToInt(), 8) }
    assertEquals(a.json, b.json)
    assertEquals(1, PerFrameProbeStats.memoHits, "misses: ${PerFrameProbeStats.memoMisses}")
    val l1 = perFrameLayer("graphicsLayer", true) { v ->
      v[LayerSlots.ALPHA] = 1f - 0.7f * p.value
      v[LayerSlots.TRANSLATION_X] = p.value * 120f
    }
    val l2 = perFrameLayer("graphicsLayer", true) { v ->
      v[LayerSlots.ALPHA] = 1f - 0.7f * p.value
      v[LayerSlots.TRANSLATION_X] = p.value * 120f
    }
    assertEquals(l1!!.json, l2!!.json)
    assertEquals(2, PerFrameProbeStats.memoHits, "misses: ${PerFrameProbeStats.memoMisses}")
  }

  // Design §37.7: six blocks of a page that come in the same way are checked at the same points.
  @Test fun theCheckPointsOfOneRangeAreMadeOnceAndACornerGetsItsOwn() {
    val blocks = List(4) { anim(1f, "in$it") }
    fun layer(p: LoggedState<Float>) = perFrameLayer("graphicsLayer", true) { v ->
      v[LayerSlots.ALPHA] = p.value
      // Not `(1f - p.value) * 24f`: near 1 the JVM's Float line is further from it than the check allows, so a JVM guest would
      // recognise each in full. A bundle computes in doubles and gets the hits.
      v[LayerSlots.TRANSLATION_Y] = p.value * 24f
    }
    val forms = blocks.map { layer(it)!!.json.toString().replace(Regex("\"id\":\\d+"), "") }
    assertEquals(3, PerFrameProbeStats.memoHits, "misses: ${PerFrameProbeStats.memoMisses}, ${PerFrameProbeStats.memoLastMiss}")
    assertEquals(1, forms.distinct().size, forms.toString())
    assertEquals(1, FormMemo.checksMade)
    // Another form over the same range: one with corners is checked around them, so not at the points above.
    repeat(2) { perFrameFloat("progress") { (blocks[0].value * 2f).coerceIn(0.25f, 0.75f) } }
    assertEquals(4, PerFrameProbeStats.memoHits)
    assertEquals(2, FormMemo.checksMade)
  }

  // Design §37.7: the setters a block leaves alone, or sets to one number, are found in one pass over the points.
  @Test fun aLayersConstantSettersAreNotRecognisedOneByOne() {
    val p = anim(1f, "in")
    val form = perFrameLayer("graphicsLayer", true) { v ->
      v[LayerSlots.ALPHA] = p.value
      v[LayerSlots.TRANSLATION_Y] = (1f - p.value) * 24f
      v[LayerSlots.SCALE_X] = 0.5f
    }
    assertTrue(form != null)
    // About 240 for the pass and as many for each of the two that follow; eight setters one by one were about 1 900.
    assertTrue(PerFrameProbeStats.lastCalls < 1000, "calls: ${PerFrameProbeStats.lastCalls}")
  }

  @Test fun theConstantsOfOnePassAreTheOnesTheRecognitionFinds() {
    val r = ProbeRange(0f, 1f)
    val shapes: List<(Float) -> Float> = listOf(
      { _ -> 1f },
      { _ -> 0f },
      { _ -> -0f },
      { x -> if (x < 0f) -0f else 0f },
      { x -> x },
      { x -> x * 24f },
      { x -> x.coerceIn(2e7f, 3e7f) },
      { x -> x.coerceAtMost(-2e7f) },
      { x -> if (x > 5f) 1f else 0f },
      { _ -> Float.NaN },
      { x -> (x - 8388608f).coerceAtLeast(0f) },
    )
    val pass = componentsOf(shapes.size, r) { x -> FloatArray(shapes.size) { shapes[it](x) } }!!
    shapes.forEachIndexed { k, f ->
      val full = kotlin.runCatching { recogniseFloat(f, r).component }.getOrNull()
      val found = pass.constants[k]
      if (found != null) {
        assertTrue(full is PerFrameComponent.Constant, "shape $k: $full")
        assertEquals(full.value.toRawBits(), found.value.toRawBits(), "shape $k")
      } else if (full is PerFrameComponent.Constant) {
        // Left to the recognition: only a zero with a sign is.
        assertEquals((-0f).toRawBits(), full.value.toRawBits(), "shape $k")
      }
    }
    assertEquals(listOf(0, 1, 6, 7), shapes.indices.filter { pass.constants[it] != null })
    // A refusal at any input is the recognition's to report.
    val refused = componentsOf(1, r) { x -> if (x > 100f) throw NotBindable("", NotBindable.Kind.THROWS) else FloatArray(1) }
    assertEquals(null, refused)
  }

  @Test fun theValuesOfOnePassGiveTheFormTheLambdaGives() {
    val r = ProbeRange(0f, 1f)
    val shapes: List<(Float) -> Float> = listOf(
      { x -> x },
      { x -> (1f - x) * 48f },
      { x -> (x * 2f).coerceIn(0.25f, 0.75f) },
      { x -> abs(x - 0.3f) * 90f },
      { x -> x * 0.5f + bump(x) },
    )
    val pass = componentsOf(shapes.size, r) { x -> FloatArray(shapes.size) { shapes[it](x) } }!!
    shapes.forEachIndexed { k, shape ->
      // A layer block writes into a `FloatArray`, which rounds on Kotlin/JS: a run for one component gives the rounded value as well.
      val f: (Float) -> Float = { x -> floatArrayOf(shape(x))[0] }
      var asked = 0
      pass.start()
      val fromPass = recogniseFloat({ x ->
        pass.at(x)?.get(k) ?: run {
          asked++
          f(x)
        }
      }, r).component
      assertEquals(recogniseFloat(f, r).component.toString(), fromPass.toString(), "shape $k")
      // A form without corners asks for nothing more.
      if (k < 2) assertEquals(0, asked, "shape $k")
    }
  }

  @Test fun aLambdaThatDiffersOnlyFarOutIsRecognisedInFullNotAnsweredFromTheRememberedForm() {
    val p = anim(0.8f, "p")
    val plain = perFrameFloat("progress") { p.value * 0.5f }
    val clamped = perFrameFloat("progress") { (p.value * 0.5f).coerceAtMost(5f) }
    assertEquals(0, PerFrameProbeStats.memoHits, "the clamp at 5 is not the line: the check sees it at 2^6")
    assertNotEquals(plain.json, clamped.json)
    val again = perFrameFloat("progress") { (p.value * 0.5f).coerceAtMost(5f) }
    assertEquals(1, PerFrameProbeStats.memoHits)
    assertEquals(clamped.json, again.json)
  }

  // Review of #541: the key and the old 24 check points (the usual points, 2^-4 .. 2^22) gave the same values for a line and for a
  // lambda that leaves the line between them and returns to it (a bump: here +100 from 200 to 300, then back to the line from 600 to
  // 1100; the review's band between 256 and 512 is the same case, which the recogniser refuses as too many corners in a gap), so the
  // bump got the line's form and was never drawn. The check is now the full recognition's own points (its ladder has 256 .. 1024).
  private fun bump(x: Float): Float = (x - 200f).coerceIn(0f, 100f) - ((x - 600f) * 0.2f).coerceIn(0f, 100f)

  @Test fun aLayerWithABumpBetweenTheCheckPointsDoesNotGetTheLinesForm() {
    val p = anim(0.8f, "p")
    val line = perFrameLayer("graphicsLayer", true) { v -> v[LayerSlots.ALPHA] = p.value * 0.5f }
    val band = perFrameLayer("graphicsLayer", true) { v -> v[LayerSlots.ALPHA] = p.value * 0.5f + bump(p.value) }
    assertEquals(0, PerFrameProbeStats.memoHits, "the bump is not the line: ${PerFrameProbeStats.memoLastMiss}")
    assertNotEquals(line!!.json, band!!.json)
    val again = perFrameLayer("graphicsLayer", true) { v -> v[LayerSlots.ALPHA] = p.value * 0.5f + bump(p.value) }
    assertEquals(1, PerFrameProbeStats.memoHits, "the bump's own form is remembered and verified: ${PerFrameProbeStats.memoLastMiss}")
    assertEquals(band.json, again!!.json)
  }

  @Test fun aTwoInputLambdaWithABumpOnOneInputDoesNotGetTheSumsForm() {
    val p = anim(0.8f, "p")
    val q = anim(0.6f, "q")
    val sum = perFrameFloat("progress") { p.value * 0.5f + q.value * 2f }
    val band = perFrameFloat("progress") { p.value * 0.5f + q.value * 2f + bump(p.value) }
    assertEquals(0, PerFrameProbeStats.memoHits, "the band is not the sum: ${PerFrameProbeStats.memoLastMiss}")
    assertNotEquals(sum.json, band.json)
  }

  @Test fun aLambdaThatBranchesOnAThirdValueFarOutIsStillRefusedAfterTheSameFormWasRemembered() {
    val p = anim(0.3f, "p")
    val q = anim(0.6f, "q")
    val r = anim(0.9f, "r")
    perFrameFloat("p") { p.value * q.value }
    val e = kotlin.runCatching { perFrameFloat("p") { if (p.value + q.value < 5f) p.value * q.value else p.value * q.value * r.value } }.exceptionOrNull()
    assertTrue(e is PerFrameLambdaException, "refused, not drawn as the product: $e")
  }

  @Test fun theSampledCheckProbesInFullAndSeesALambdaThatChanged() {
    val p = anim(0.8f, "p")
    perFrameFloat("progress") { p.value * 0.5f }
    PerFrameProbes.bypassMemo = true
    perFrameFloat("progress") { p.value * 0.5f }
    PerFrameProbes.bypassMemo = false
    assertEquals(0, PerFrameProbeStats.memoHits, "bypassed: recognised in full")
  }

  @Test fun theMemoIsBoundedAndForgetsTheLeastRecentlyUsed() {
    val p = anim(0.8f, "p")
    for (i in 0 until FormMemo.SIZE + 20) perFrameFloat("progress") { p.value * (i + 2).toFloat() }
    assertTrue(FormMemo.size <= FormMemo.SIZE)
  }

  @Test fun theCostOfAnOffsetOverTwoValuesIsFewerCallsThanBeforeAndTheSameForm() {
    val p = anim(0.8f, "p")
    val q = anim(0.6f, "q")
    PerFrameProbeStats.memoEnabled = false
    try {
      val form = perFrameIntOffset("offset") { IntOffset((p.value * q.value * 120f).roundToInt(), 8) }
      // 2 679 before the results were kept across the two axes (§37.5).
      assertTrue(PerFrameProbeStats.lastCalls < 2200, "calls: ${PerFrameProbeStats.lastCalls}")
      assertTrue(form.json.toString().contains("\"rnd\""), form.json.toString())
    } finally {
      PerFrameProbeStats.memoEnabled = true
    }
  }
}
