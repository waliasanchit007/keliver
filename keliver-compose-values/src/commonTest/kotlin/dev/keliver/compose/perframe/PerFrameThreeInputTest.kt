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
package dev.keliver.compose.perframe

import dev.keliver.compose.animation.core.AnimatedRef
import dev.keliver.compose.animation.core.AnimationMismatches
import dev.keliver.compose.animation.core.FloatReadHandle
import dev.keliver.compose.animation.core.LoggedState
import dev.keliver.compose.ui.unit.IntOffset
import dev.keliver.compose.wire.CompiledPerFrameForm
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.PerFrameComponent
import dev.keliver.compose.wire.PerFrameForm
import dev.keliver.compose.wire.PerFrameFormException
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * MS4-51b remainder (design §37.4 (D) and (E)): a lambda or a layer block over THREE host values (each setter follows one, two,
 * or all three: a sum or a product), and `Modifier.offset {}` over two host values (a rounded sum, product or shifted product).
 * Every form is decoded as a host decodes it and measured against the lambda over a grid of the inputs.
 */
@OptIn(KeliverGeneratedApi::class)
class PerFrameThreeInputTest {
  @BeforeTest fun debugBuild() {
    PerFrameProbes.strictOverride = true
    PerFrameCache.clear()
    PerFrameBudget.reset()
  }

  @AfterTest fun followTheHost() {
    PerFrameProbes.strictOverride = null
    PerFrameProbes.pending.clear()
    AnimationMismatches.sink = { println("keliver-compose: $it") }
    AnimationMismatches.reset()
  }

  private fun anim(target: Float, label: String? = null): LoggedState<Float> {
    val h = FloatReadHandle()
    h.ref = AnimatedRef(h.id, null, label = label)
    return LoggedState(target, h)
  }

  private fun layer(block: (FloatArray) -> Unit): PerFrameForm? = perFrameLayer("Modifier.graphicsLayer { … }", debug = true, block)

  private val unit = 0f..1f

  private fun grid(r: ClosedFloatingPointRange<Float>, n: Int = 9) = List(n) { fr(r.start + (r.endInclusive - r.start) * (it - 1) / (n - 3f)) }

  /** Component [index] of [form] against [f] over a grid of three inputs (usual ranges and beyond): (not bitwise, max ULPs, points). */
  private fun measure3(
    form: CompiledPerFrameForm,
    index: Int,
    rx: ClosedFloatingPointRange<Float>,
    ry: ClosedFloatingPointRange<Float>,
    rz: ClosedFloatingPointRange<Float>,
    f: (Float, Float, Float) -> Float,
  ): Triple<Int, Double, Int> {
    var notBitwise = 0
    var max = 0.0
    var n = 0
    for (x in grid(rx)) {
      for (y in grid(ry)) {
        for (z in grid(rz)) {
          n++
          val lambda = fr(f(x, y, z))
          val host = form.eval3(index, x, y, z)
          if (host.toRawBits() == lambda.toRawBits()) continue
          notBitwise++
          val term = maxOf(abs(host.toDouble()), abs(lambda.toDouble()), 1.0)
          max = maxOf(max, abs(host.toDouble() - lambda) / ulpOf(term))
        }
      }
    }
    return Triple(notBitwise, max, n)
  }

  @Test fun aLambdaOfThreeReadsThatFollowsTwoIsAFormOverThatPair() {
    // Three values are read (so the form has in3) but the value follows p and r only: `on` over inputs 0 and 2.
    val p = anim(0.3f, label = "p")
    val q = anim(0.6f, label = "q")
    val r = anim(0.9f, label = "r")
    val form = perFrameFloat("LinearProgressIndicator(progress = { … })") { 0f * q.value + p.value * r.value }
    val json = form.json as JsonObject
    assertEquals(2, json.getValue("v").jsonPrimitive.content.toInt())
    assertTrue("in3" in json, json.toString())
    val c = form.compile()
    assertTrue(c.hasThird && c.hasSecond)
    // The inputs are in the order they are first read: q, p, r. The value follows p and r: inputs 1 and 2.
    val on = c.components[0] as PerFrameComponent.On
    assertEquals(1 to 2, on.i to on.j)
    val (notBitwise, _, _) = measure3(c, 0, unit, unit, unit) { _, b, d -> b * d }
    assertEquals(0, notBitwise)
  }

  @Test fun aSetterThatSeemsToIgnoreAnInputButDoesNotIsRefusedNotDrawnWrong() {
    // Review of #523, item 1: `rot` is below 1 around the points the dependence test varies the inputs at, so `scale` moved nothing
    // there and was dropped; the host then drew the wrong alpha whenever rot > 1. The result is now checked where all three vary.
    val off = anim(5f, label = "offset")
    val scale = anim(1f, label = "scale")
    val rot = anim(0.5f, label = "rotation")
    val e = assertFailsWith<PerFrameLambdaException> {
      layer { v ->
        v[LayerSlots.TRANSLATION_X] = off.value
        v[LayerSlots.ALPHA] = scale.value * (rot.value - 1f).coerceAtLeast(0f)
      }
    }
    assertTrue("Modifier.graphicsLayer" in e.message!!, e.message)
    PerFrameCache.clear()
    val p = anim(0.3f, label = "p")
    val q = anim(0.4f, label = "q")
    val r = anim(0.9f, label = "r")
    val f = assertFailsWith<PerFrameLambdaException> {
      perFrameFloat("p") { (p.value - 1f).coerceAtLeast(0f) * (q.value - 1f).coerceAtLeast(0f) * r.value }
    }
    assertTrue("host values" in f.message!!, f.message)
  }

  @Test fun aThresholdBelowTheLowestCheckPointIsRefusedOrDrawnRight() {
    // Review of #523 (verify round), item 1: the check dropped the lowest grid point, so `scale * (0.05f - p).coerceAtLeast(0f) * 20f`
    // with p at rest at 1 was recognised without `scale` and drew the wrong alpha wherever p < 0.05 and scale was not at rest.
    val off = anim(5f, label = "offset")
    val scale = anim(1f, label = "scale")
    val p = anim(1f, label = "p")
    val lambda = { s: Float, pp: Float -> s * (0.05f - pp).coerceAtLeast(0f) * 20f }
    val form = try {
      layer { v ->
        v[LayerSlots.TRANSLATION_X] = off.value
        v[LayerSlots.ALPHA] = lambda(scale.value, p.value)
      }
    } catch (e: PerFrameLambdaException) {
      println("MS4-51b three inputs | threshold refused | ${e.message!!.replace('\n', ' ')}")
      return
    }
    assertNotNull(form)
    // Recognised: then it must be right where p is below the threshold and scale moves (inputs in read order: offset, scale, p).
    val c = form.compile()
    val alpha = c.ctor!!.removePrefix("Layer:").split(',').indexOf("alpha")
    println("MS4-51b three inputs | threshold | ${c.ctor} | ${c.components}")
    for (pp in listOf(-0.3f, 0f, 0.02f)) {
      for (s in listOf(0.5f, 2f)) {
        val host = c.eval3(alpha, 5f, s, pp)
        assertEquals(lambda(s, pp), host, 1e-4f, "p=$pp scale=$s: ${c.components}")
      }
    }
  }

  @Test fun theCheckGridKeepsItsLowestPointSoAThresholdBelowTheUsualRangeIsSeen() {
    // Same case, straight at the recogniser: `scale` is invisible at every dependence base (p >= 0.4 there), and only the lowest
    // check point (p = -0.37) shows it. With `thin()` dropping that point, the form `20 * (0.05 - p)` was accepted without `scale`.
    val ranges = listOf(ProbeRange(0f, 5f), ProbeRange(0f, 1f), ProbeRange(0f, 1f))
    val f = { _: Float, scale: Float, p: Float -> scale * (-0.2f - p).coerceAtLeast(0f) * 20f }
    val found = try {
      recogniseThree(f, ranges, listOf(5f, 1f, 1f)).component
    } catch (e: NotBindable) {
      println("MS4-51b three inputs | threshold refused | ${e.message}")
      return
    }
    println("MS4-51b three inputs | threshold recognised | $found")
    for (p in listOf(-0.5f, -0.3f)) {
      for (s in listOf(0.5f, 2f)) {
        assertEquals(f(5f, s, p), found.eval3(5f, s, p), 1e-4f, "p=$p scale=$s: $found")
      }
    }
  }

  @Test fun aSetterOverAllThreeIsRefused() {
    val p = anim(0.3f, label = "p")
    val q = anim(0.6f, label = "q")
    val r = anim(0.9f, label = "r")
    val e = assertFailsWith<PerFrameLambdaException> { perFrameFloat("p") { p.value * q.value * r.value } }
    assertTrue("all three" in e.message!!, e.message)
  }

  @Test fun anOffsetCannotThrowOnANaN() {
    // `0 * Infinity` is NaN, which `roundToInt()` refuses: the host draws `fb` instead (review of #523).
    val c = PerFrameComponent.Rounded(PerFrameComponent.Prod(PerFrameComponent.Constant(0f), PerFrameComponent.Constant(Float.POSITIVE_INFINITY)))
    assertEquals(null, c.evalInt2OrNull(0f, 0f))
    assertTrue(c.eval2(0f, 0f).isNaN())
    assertEquals(7, PerFrameComponent.Rounded(PerFrameComponent.Prod(PerFrameComponent.Constant(7f), PerFrameComponent.Constant(1f))).evalInt2OrNull(0f, 0f))
  }

  @Test fun aTransformBlockWhereEachSetterFollowsOneOrTwoOfThreeValues() {
    // Google's TransformableSample: `translationX = -offset.x * scale; scaleX = scale; rotationZ = rotation`, plus two setters over
    // the other pairs.
    val off = anim(5f, label = "offset")
    val scale = anim(1f, label = "scale")
    val rot = anim(0f, label = "rotation")
    var runs = 0
    val form = layer { v ->
      runs++
      v[LayerSlots.TRANSLATION_X] = -off.value * scale.value
      v[LayerSlots.SCALE_X] = scale.value
      v[LayerSlots.SCALE_Y] = scale.value
      v[LayerSlots.ROTATION_Z] = rot.value
      v[LayerSlots.ALPHA] = scale.value * rot.value
      v[LayerSlots.TRANSLATION_Y] = off.value + rot.value * 2f
    }
    assertNotNull(form)
    val c = form.compile()
    println("MS4-51b three inputs | transform block | ${c.ctor} | ${PerFrameProbeStats.lastCalls} calls | $runs block runs | ${c.components}")
    assertEquals("Layer:alpha,translationX,translationY,scaleX,scaleY,rotationZ", c.ctor)
    val byName = c.ctor!!.removePrefix("Layer:").split(',').withIndex().associate { (i, n) -> n to c.components[i] }
    assertTrue(byName.getValue("translationX") is PerFrameComponent.Prod || byName.getValue("translationX") is PerFrameComponent.ShiftedProd)
    assertTrue(byName.getValue("scaleX") is PerFrameComponent.OfSecond)
    assertTrue(byName.getValue("rotationZ") is PerFrameComponent.OfThird)
    val alpha = byName.getValue("alpha") as PerFrameComponent.On
    assertEquals(1 to 2, alpha.i to alpha.j)
    val ty = byName.getValue("translationY") as PerFrameComponent.On
    assertEquals(0 to 2, ty.i to ty.j)
    val names = c.ctor!!.removePrefix("Layer:").split(',')
    val ranges = listOf(0f..5f, unit, 0f..90f)
    fun check(name: String, f: (Float, Float, Float) -> Float) {
      val (notBitwise, max, n) = measure3(c, names.indexOf(name), ranges[0], ranges[1], ranges[2], f)
      println("MS4-51b three inputs | transform $name | $notBitwise of $n not bitwise | max $max ULPs")
      assertTrue(max <= 12.0, "$name: $max ULPs")
    }
    check("translationX") { a, b, _ -> -a * b }
    check("scaleX") { _, b, _ -> b }
    check("rotationZ") { _, _, d -> d }
    check("alpha") { _, b, d -> b * d }
    check("translationY") { a, _, d -> a + d * 2f }
    // A host decodes what the guest wrote, through its JSON.
    val again = PerFrameForm(Json.parseToJsonElement(form.json.toString())).compile()
    assertEquals(c.components.toString(), again.components.toString())
  }

  @Test fun aSetterOfNoInputIsLeftToTheRecording() {
    val a = anim(1f, label = "a")
    val b = anim(0.5f, label = "b")
    val d = anim(0.2f, label = "d")
    val form = layer { v ->
      v[LayerSlots.ALPHA] = a.value
      v[LayerSlots.SCALE_X] = b.value
      v[LayerSlots.ROTATION_Z] = d.value
      v[LayerSlots.TRANSLATION_X] = 12f
    }
    assertNotNull(form)
    assertEquals("Layer:alpha,scaleX,rotationZ", form.compile().ctor)
  }

  @Test fun aMixOfThreeIsRefusedNamingTheFormsItKnows() {
    val p = anim(0.3f, label = "p")
    val q = anim(0.6f, label = "q")
    val r = anim(0.9f, label = "r")
    val mixes = listOf<Pair<String, (Float, Float, Float) -> Float>>(
      "maxOf(p, q, r)" to { a, b, d -> maxOf(a, b, d) },
      "p * q + r" to { a, b, d -> a * b + d },
      "p + q * r" to { a, b, d -> a + b * d },
      "p * p * q * r" to { a, b, d -> a * a * b * d },
    )
    for ((name, f) in mixes) {
      PerFrameCache.clear()
      val e = assertFailsWith<PerFrameLambdaException>(name) { perFrameFloat(name) { f(p.value, q.value, r.value) } }
      println("MS4-51b three inputs | refused $name | ${e.message!!.take(160)}")
      assertTrue("host values" in e.message!!, "$name: ${e.message}")
    }
  }

  @Test fun fourHostValuesAndAnOffsetOverThreeAreStillRefused() {
    val p = anim(0.3f, label = "p")
    val q = anim(0.6f, label = "q")
    val r = anim(0.9f, label = "r")
    val s = anim(0.2f, label = "s")
    val four = assertFailsWith<PerFrameLambdaException> { perFrameFloat("p") { p.value * q.value * r.value * s.value } }
    assertTrue("reads 4 host values" in four.message!!, four.message)
    val offset = assertFailsWith<PerFrameLambdaException> { perFrameIntOffset("Modifier.offset { … }") { IntOffset((p.value * q.value * r.value * 100f).roundToInt(), 0) } }
    assertTrue("reads 3 host values" in offset.message!!, offset.message)
  }

  @Test fun aThirdReadOnlyAtSomeInputsIsRefused() {
    val p = anim(0.3f, label = "p")
    val q = anim(0.6f, label = "q")
    val r = anim(0.9f, label = "r")
    val s = anim(0.2f, label = "s")
    val e = assertFailsWith<PerFrameLambdaException> {
      perFrameFloat("p") { if (p.value + q.value + r.value < 20f) p.value * q.value else p.value * q.value * s.value }
    }
    assertTrue("four host values" in e.message!! || "a branch" in e.message!!, e.message)
  }

  // ---- (E) Modifier.offset {} over two host values ----

  private class IntMeasured(val points: Int, val different: Int, val maxDiff: Int, val farFromHalf: Int)

  /** The host's rounded components against the lambda's, over a grid: they may differ by one only where the exact value is within ULPs of a half. */
  private fun measureInt(
    form: CompiledPerFrameForm,
    index: Int,
    rx: ClosedFloatingPointRange<Float>,
    ry: ClosedFloatingPointRange<Float>,
    exact: (Float, Float) -> Double,
    f: (Float, Float) -> Int,
  ): IntMeasured {
    var different = 0
    var maxDiff = 0
    var farFromHalf = 0
    var n = 0
    for (x in grid(rx, 41)) {
      for (y in grid(ry, 41)) {
        n++
        val host = form.evalInt2(index, x, y)
        val lambda = f(x, y)
        if (host == lambda) continue
        different++
        maxDiff = maxOf(maxDiff, abs(host - lambda))
        val e = exact(x, y)
        // Not near a half: more than 1e-3 of a pixel away.
        if (abs(abs(e - floor(e)) - 0.5) > 1e-3) farFromHalf++
      }
    }
    return IntMeasured(n, different, maxDiff, farFromHalf)
  }

  @Test fun anOffsetOfAProductOfTwoValuesIsARoundedProduct() {
    val drag = anim(120f, label = "drag")
    val slide = anim(0.5f, label = "slide")
    val form = perFrameIntOffset("Modifier.offset { … }") {
      IntOffset((drag.value * slide.value).roundToInt(), (drag.value * 0.25f).roundToInt())
    }
    val json = form.json as JsonObject
    val out = json.getValue("out").toString()
    assertTrue("rnd" in out, out)
    val c = form.compile()
    assertEquals(PerFrameForm.CTOR_INT_OFFSET, c.ctor)
    assertTrue(c.hasSecond)
    val m = measureInt(c, 0, 0f..120f, unit, { a, b -> a.toDouble() * b }) { a, b -> (a * b).roundToInt() }
    println("MS4-51b offset over two | (drag * slide).roundToInt() | ${c.components[0]} | ${PerFrameProbeStats.lastCalls} calls | ${m.different} of ${m.points} differ (max ${m.maxDiff}, ${m.farFromHalf} far from a half)")
    assertTrue(m.maxDiff <= 1 && m.farFromHalf == 0, "${c.components[0]}")
    // The y component follows the first input only: a rounded line.
    val my = measureInt(c, 1, 0f..120f, unit, { a, _ -> a * 0.25 }) { a, _ -> (a * 0.25f).roundToInt() }
    assertTrue(my.maxDiff <= 1 && my.farFromHalf == 0, "${c.components[1]}")
  }

  @Test fun anOffsetOfASumAndOfAShiftedProductAndOfTheSecondValueAlone() {
    val a = anim(40f, label = "a")
    val b = anim(0.5f, label = "b")
    val form = perFrameIntOffset("Modifier.offset { … }") {
      IntOffset((a.value + b.value * 100f).roundToInt(), (100f - a.value * b.value).roundToInt())
    }
    val c = form.compile()
    val sum = measureInt(c, 0, 0f..40f, unit, { x, y -> x + y * 100.0 }) { x, y -> (x + y * 100f).roundToInt() }
    println("MS4-51b offset over two | sum | ${c.components[0]} | ${PerFrameProbeStats.lastCalls} calls | ${sum.different} of ${sum.points} differ (max ${sum.maxDiff})")
    assertTrue(sum.maxDiff <= 1 && sum.farFromHalf == 0, "${c.components[0]}")
    val sp = measureInt(c, 1, 0f..40f, unit, { x, y -> 100.0 - x.toDouble() * y }) { x, y -> (100f - x * y).roundToInt() }
    println("MS4-51b offset over two | shifted product | ${c.components[1]} | ${sp.different} of ${sp.points} differ (max ${sp.maxDiff})")
    assertTrue(sp.maxDiff <= 1 && sp.farFromHalf == 0, "${c.components[1]}")

    PerFrameCache.clear()
    val second = perFrameIntOffset("Modifier.offset { … }") { IntOffset((a.value * 0f + b.value * 80f).roundToInt(), 0) }.compile()
    assertTrue(second.components[0] is PerFrameComponent.OfSecond, second.components[0].toString())
    assertEquals(40, second.evalInt2(0, 7f, 0.5f))
  }

  @Test fun aShiftedProductWithANonRoundOffsetIsFittedExactlyOrRefused() {
    // Review of #523, item 2: k came from a noisy median and a k off by hundredths passed the 49-point check; a pixel off, silently.
    val a = anim(40f, label = "a")
    val b = anim(0.5f, label = "b")
    val form = perFrameIntOffset("Modifier.offset { … }") { IntOffset((123.4f - a.value * b.value * 0.5f).roundToInt(), 0) }
    val c = form.compile()
    val sp = measureInt(c, 0, 0f..40f, unit, { x, y -> 123.4 - x.toDouble() * y * 0.5 }) { x, y -> (123.4f - x * y * 0.5f).roundToInt() }
    println("MS4-51b offset over two | non-round k | ${c.components[0]} | ${PerFrameProbeStats.lastCalls} calls | ${sp.different} of ${sp.points} differ (max ${sp.maxDiff}, ${sp.farFromHalf} far from a half)")
    assertTrue(sp.maxDiff <= 1 && sp.farFromHalf == 0, "${c.components[0]}")
    // A second, with a k of one more decimal and the other way round.
    PerFrameCache.clear()
    val c2 = perFrameIntOffset("Modifier.offset { … }") { IntOffset((a.value * b.value * 0.75f - 17.35f).roundToInt(), 0) }.compile()
    val sp2 = measureInt(c2, 0, 0f..40f, unit, { x, y -> x.toDouble() * y * 0.75 - 17.35 }) { x, y -> (x * y * 0.75f - 17.35f).roundToInt() }
    println("MS4-51b offset over two | non-round k 2 | ${c2.components[0]} | ${sp2.different} of ${sp2.points} differ (max ${sp2.maxDiff}, ${sp2.farFromHalf} far from a half)")
    assertTrue(sp2.maxDiff <= 1 && sp2.farFromHalf == 0, "${c2.components[0]}")
  }

  @Test fun theBaseWithFewestIntMissesWinsOverASimplerCandidateFromALaterBase() {
    // Review of #523 (verify round), item 2: the choice between bases compared the score alone.
    val a = anim(40f, label = "a")
    val b = anim(0.5f, label = "b")
    val lambdas = listOf<Pair<(Float, Float) -> Int, (Float, Float) -> Double>>(
      { x: Float, y: Float -> (x * y * 0.3f + 7.77f).roundToInt() } to { x, y -> x.toDouble() * y * 0.3 + 7.77 },
      { x: Float, y: Float -> (200.3f - x * y * 0.7f).roundToInt() } to { x, y -> 200.3 - x.toDouble() * y * 0.7 },
      { x: Float, y: Float -> (x * y * 0.9f + 0.37f).roundToInt() } to { x, y -> x.toDouble() * y * 0.9 + 0.37 },
      { x: Float, y: Float -> (x * 0.45f + y * 33.3f + 0.2f).roundToInt() } to { x, y -> x * 0.45 + y.toDouble() * 33.3 + 0.2 },
    )
    for ((i, pair) in lambdas.withIndex()) {
      val (f, exact) = pair
      PerFrameCache.clear()
      val c = try {
        perFrameIntOffset("Modifier.offset { … }") { IntOffset(f(a.value, b.value), 0) }.compile()
      } catch (e: PerFrameLambdaException) {
        println("MS4-51b offset over two | bases $i | refused")
        continue
      }
      val m = measureInt(c, 0, 0f..40f, unit, exact, f)
      println("MS4-51b offset over two | bases $i | ${c.components[0]} | ${m.different} of ${m.points} differ (max ${m.maxDiff}, ${m.farFromHalf} far from a half)")
      assertTrue(m.maxDiff <= 1 && m.farFromHalf == 0, "$i: ${c.components[0]}")
    }
  }

  @Test fun anOffsetOfAnUnroundedMixIsRefused() {
    val a = anim(40f, label = "a")
    val b = anim(0.5f, label = "b")
    val e = assertFailsWith<PerFrameLambdaException> {
      perFrameIntOffset("Modifier.offset { … }") { IntOffset((a.value * a.value * b.value).roundToInt(), 0) }
    }
    assertTrue("rounded" in e.message!! || "not in this version" in e.message!! || "neither" in e.message!!, e.message)
    PerFrameCache.clear()
    val truncated = assertFailsWith<PerFrameLambdaException> {
      perFrameIntOffset("Modifier.offset { … }") { IntOffset((a.value * b.value * 100f).toInt(), 0) }
    }
    println("MS4-51b offset over two | toInt() refused | ${truncated.message!!.take(160)}")
  }

  // ---- the decoder ----

  private fun threeForm(out: String, extra: String = "", version: Int = 2, ctor: String? = null, fb: String = "[0]"): String {
    val p = anim(0.3f, label = "p")
    val base = perFrameFloat("p") { p.value }.json.jsonObject.getValue("in").toString()
    return """{"v":$version,"in":$base,"in2":$base,"in3":$base,"out":$out${if (ctor != null) ""","ctor":"$ctor"""" else ""}$extra,"fb":$fb}"""
  }

  private fun refused(json: String, part: String) {
    val e = assertFailsWith<PerFrameFormException>(json) { PerFrameForm(Json.parseToJsonElement(json)).compile() }
    assertTrue(part in e.message!!, "${e.message} (wanted '$part')")
  }

  private val pass = """{"pass":true}"""

  @Test fun theDecoderAcceptsTheNewKindsAndRefusesEveryMalformation() {
    val ok = listOf(
      """[{"z":$pass}]""",
      """[{"z":{"lines":[[2,0]]}}]""",
      """[{"on":[1,2],"c":{"prod":[$pass,$pass]}}]""",
      """[{"on":[0,2],"c":{"sprod":[1,-1,$pass,$pass]}}]""",
    )
    for (out in ok) PerFrameForm(Json.parseToJsonElement(threeForm(out))).compile()
    // `sum3` and `prod3` are not in the grammar (no sample needs them): an unknown component kind.
    refused(threeForm("""[{"prod3":[$pass,$pass,$pass]}]"""), "unknown kind")
    refused(threeForm("""[{"sum3":[$pass,$pass,$pass]}]"""), "unknown kind")
    refused(threeForm("""[{"z":{"z":$pass}}]"""), "nests")
    refused(threeForm("""[{"on":[2,1],"c":{"prod":[$pass,$pass]}}]"""), "i < j")
    refused(threeForm("""[{"on":[0,3],"c":{"prod":[$pass,$pass]}}]"""), "i < j")
    refused(threeForm("""[{"on":[0,1],"c":$pass}]"""), "something other than")
    refused(threeForm("""[{"on":[0,1],"c":{"y":$pass}}]"""), "something other than")
    refused(threeForm("""[{"on":[0,1]}]"""), "no 'c'")
    refused(threeForm("""[{"on":[0,1],"c":{"sum":[$pass,$pass]},"x":1}]"""), "unknown key")
    refused(threeForm("""[{"z":$pass,"extra":1}]"""), "unknown key")
    refused(threeForm("""[{"rnd":{"sum":[$pass,$pass]}}]"""), "outside an IntOffset")
    refused(threeForm("""[{"z":$pass},{"k":1}]""", ctor = "IntOffset", fb = "[0,0]"), "three inputs")
    refused(threeForm("""[{"z":$pass}]""", version = 1), "in a version-1 form")
    // A kind over three inputs in a form with two, a third input without a second.
    val two = threeForm("""[{"z":$pass}]""").replace(Regex(""","in3":\{"anim":\{[^}]*\},[^}]*\}"""), "")
    refused(two, "needs 3")
    val noSecond = threeForm("""[{"k":1}]""").replace(Regex(""","in2":\{"anim":\{[^}]*\},[^}]*\}"""), "")
    refused(noSecond, "'in3' without 'in2'")
  }

  @Test fun theOffsetKindsAreOnlyInAnIntOffsetFormAndNeverUnrounded() {
    val p = anim(0.3f, label = "p")
    val base = perFrameFloat("p") { p.value }.json.jsonObject.getValue("in").toString()
    fun off(x: String, y: String = """{"k":0}""") = """{"v":2,"in":$base,"in2":$base,"out":[$x,$y],"ctor":"IntOffset","fb":[0,0]}"""
    PerFrameForm(Json.parseToJsonElement(off("""{"rnd":{"prod":[{"lines":[[100,0]]},$pass]}}"""))).compile()
    PerFrameForm(Json.parseToJsonElement(off("""{"rnd":{"sprod":[100,-1,$pass,$pass]}}""", """{"y":{"lines":[[2,0]],"r":true}}"""))).compile()
    refused(off("""{"prod":[$pass,$pass]}"""), "not rounded")
    refused(off("""{"sum":[$pass,$pass]}"""), "not rounded")
    refused(off("""{"y":$pass}"""), "not rounded")
    refused(off("""{"rnd":$pass}"""), "rounds something other than")
    refused(off("""{"rnd":{"rnd":{"sum":[$pass,$pass]}}}"""), "rounds something other than")
    refused(off("""{"rnd":{"prod":[$pass,{"prod":[$pass,$pass]}]}}"""), "nests")
    // A form with one input keeps the old rule.
    val one = """{"v":1,"in":$base,"out":[{"rnd":{"sum":[$pass,$pass]}},{"k":0}],"ctor":"IntOffset","fb":[0,0]}"""
    refused(one, "in a form with one input")
  }

  @Test fun everyEarlierFormKeepsItsBytes() {
    // The wire of the one- and two-input forms is unchanged: nothing carries in3, z, on, sum3, prod3 or rnd.
    val p = anim(0.3f, label = "p")
    val q = anim(0.6f, label = "q")
    val one = perFrameFloat("p") { p.value * 2f + 1f }.json.toString()
    val two = perFrameFloat("p") { p.value * q.value }.json.toString()
    val sprod = perFrameFloat("p") { 1f - p.value * q.value }.json.toString()
    for (s in listOf(one, two, sprod)) {
      for (k in listOf("in3", "\"z\"", "\"on\"", "sum3", "prod3", "rnd")) assertTrue(k !in s, "$k in $s")
    }
    assertEquals(1, PerFrameForm(Json.parseToJsonElement(one)).json.jsonObject.getValue("v").jsonPrimitive.content.toInt())
    assertTrue("""{"prod":[{"pass":true},{"pass":true}]}""" in two, two)
    assertTrue("sprod" in sprod, sprod)
    assertEquals(JsonPrimitive(2), PerFrameForm(Json.parseToJsonElement(two)).json.jsonObject.getValue("v"))
  }
}
