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
import dev.keliver.compose.remote.PerFrameField
import dev.keliver.compose.remote.RemoteObject
import dev.keliver.compose.ui.unit.IntOffset
import dev.keliver.compose.wire.CompiledPerFrameForm
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.PerFrameComponent
import dev.keliver.compose.wire.PerFrameForm
import dev.keliver.compose.wire.PerFrameFormException
import dev.keliver.compose.wire.PerFrameLayerForm
import dev.keliver.compose.wire.PerFrameRemoteInput
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

/**
 * MS4-51b remainder (design §37.4): a lambda that reads TWO host values (a remote object's field and an animated value, or two
 * animated values) is a sum `f(x) + g(y)` or a product `f(x) * g(y)` of one form of each, written as version 2 with `in2`.
 * Every form is decoded as a host decodes it and measured against the lambda over a grid of the two inputs.
 */
class PerFrameTwoInputTest {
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

  private fun swipe(progress: Float? = null): RemoteObject =
    RemoteObject(RemoteObject.nextId(), 9, name = "SwipeToDismissBoxState").apply {
      perFrame(1, PerFrameField("SwipeToDismissBoxState.progress", 0f, 1f, 0f, 1f))
      progress?.let { seed(1, JsonPrimitive(it)) }
    }

  private fun RemoteObject.progress(): Float = read(1)?.jsonPrimitive?.floatOrNull() ?: 0f

  private fun kotlinx.serialization.json.JsonElement.floatOrNull(): Float? = (this as? JsonPrimitive)?.content?.toFloatOrNull()

  private class Measured(val maxUlps: Double, val points: Int, val notBitwise: Int)

  /** The host's evaluation of component [index] against [f] over a grid of both inputs (usual ranges, and beyond them). */
  private fun measure(form: CompiledPerFrameForm, index: Int, xr: ClosedFloatingPointRange<Float>, yr: ClosedFloatingPointRange<Float>, f: (Float, Float) -> Float): Measured {
    val random = Random(37)
    val pts = ArrayList<Pair<Float, Float>>()
    for (i in 0..40) {
      for (j in 0..40) {
        pts += fr(xr.start + (xr.endInclusive - xr.start) * i / 40f) to fr(yr.start + (yr.endInclusive - yr.start) * j / 40f)
      }
    }
    repeat(2000) {
      pts += fr(xr.start + (xr.endInclusive - xr.start) * random.nextFloat() * 1.5f - 0.2f) to
        fr(yr.start + (yr.endInclusive - yr.start) * random.nextFloat() * 1.5f - 0.2f)
    }
    var max = 0.0
    var notBitwise = 0
    for ((x, y) in pts) {
      val lambda = fr(f(x, y))
      val host = form.eval2(index, x, y)
      if (host.toRawBits() == lambda.toRawBits()) continue
      notBitwise++
      // Absolute, against a unit of 1: the lambdas here are of order 1, and a sum or a product near a root has a tiny value
      // whose ULP says nothing (the host's parts carry the rounding of their coefficients).
      val term = maxOf(abs(host.toDouble()), abs(lambda.toDouble()), 1.0)
      max = maxOf(max, abs(host.toDouble() - lambda) / ulpOf(term))
    }
    return Measured(max, pts.size, notBitwise)
  }

  private fun compile(form: PerFrameForm): CompiledPerFrameForm = form.compile()

  private fun component(form: CompiledPerFrameForm, index: Int = 0): PerFrameComponent = form.components[index]

  @Test fun aRemoteFieldTimesAnAnimatedValueIsAProductOfTwoPassThroughs() {
    val s = swipe(progress = 0.4f)
    val fill = anim(0.8f, label = "fill")
    val form = perFrameFloat("LinearProgressIndicator(progress = { … })") { s.progress() * fill.value }
    val json = form.json as JsonObject
    assertEquals(2, json.getValue("v").jsonPrimitive.content.toInt())
    assertTrue(json.getValue("in").toString().contains("remote"), json.toString())
    assertTrue(json.getValue("in2").toString().contains("anim"), json.toString())
    assertEquals("""[{"prod":[{"pass":true},{"pass":true}]}]""", json.getValue("out").toString())
    val c = compile(form)
    assertEquals(PerFrameRemoteInput(s.id, 9, 1), c.remote)
    assertNotNull(c.input2)
    assertTrue(c.hasSecond)
    assertEquals(0.32f, c.fallback.single(), 1e-6f)
    val m = measure(c, 0, 0f..1f, 0f..1f) { p, q -> p * q }
    println("MS4-51b two inputs | progress * fill | ${PerFrameProbeStats.lastCalls} calls | ${m.points} points | ${m.notBitwise} not bitwise | max ${m.maxUlps} ULPs")
    assertEquals(0, m.notBitwise, "p * q is bit for bit: ${component(c)}")
    assertFalse(s.observes(1), "a probe never observes a per-frame field")
  }

  private fun assertFalse(v: Boolean, message: String) = assertTrue(!v, message)

  @Test fun theProductAtAProgressOfZeroIsStillAProduct() {
    // At rest progress is 0: the slice through the rest point is constant, so the recognition moves to another base.
    val s = swipe(progress = 0f)
    val fill = anim(1f)
    val form = compile(perFrameFloat("p") { s.progress() * fill.value })
    assertEquals(0, measure(form, 0, 0f..1f, 0f..1f) { p, q -> p * q }.notBitwise)
  }

  @Test fun partsAreLinesAndClampsAndTheProductStaysWithinTheTolerance() {
    val p = anim(0f, label = "p")
    val q = anim(0.7f, label = "q")
    val cases = listOf<Triple<String, (Float, Float) -> Float, Boolean>>(
      Triple("(1f - p) * q", { a, b -> (1f - a) * b }, true),
      Triple("p * 0.5f * q", { a, b -> a * 0.5f * b }, false),
      Triple("p.coerceIn(0.2f, 0.8f) * q", { a, b -> a.coerceIn(0.2f, 0.8f) * b }, false),
      Triple("(p * 3f + 1f) * (q * 2f - 0.5f)", { a, b -> (a * 3f + 1f) * (b * 2f - 0.5f) }, false),
      Triple("abs(p - 0.5f) * q", { a, b -> abs(a - 0.5f) * b }, false),
    )
    for ((name, f, bitwise) in cases) {
      PerFrameCache.clear()
      val form = compile(perFrameFloat(name) { f(p.value, q.value) })
      val m = measure(form, 0, 0f..1f, 0f..1f, f)
      println("MS4-51b two inputs | $name | ${component(form)} | ${PerFrameProbeStats.lastCalls} calls | ${m.notBitwise} of ${m.points} not bitwise | max ${m.maxUlps} ULPs")
      assertTrue(m.maxUlps <= 8.0, "$name: ${m.maxUlps} ULPs, ${component(form)}")
      if (bitwise) assertEquals(0, m.notBitwise, "$name: ${component(form)}")
    }
  }

  @Test fun sumsAreSumsOfOneFormOfEach() {
    val p = anim(0.3f, label = "p")
    val q = anim(2f, label = "q")
    val cases = listOf<Triple<String, (Float, Float) -> Float, Boolean>>(
      Triple("p + q", { a, b -> a + b }, true),
      Triple("p + 0.5f * q", { a, b -> a + 0.5f * b }, true),
      Triple("1f - p + q * 0.25f", { a, b -> 1f - a + b * 0.25f }, false),
      Triple("p.coerceIn(0f, 1f) + q.coerceIn(0f, 4f)", { a, b -> a.coerceIn(0f, 1f) + b.coerceIn(0f, 4f) }, false),
    )
    for ((name, f, bitwise) in cases) {
      PerFrameCache.clear()
      val form = compile(perFrameFloat(name) { f(p.value, q.value) })
      val m = measure(form, 0, 0f..1f, 0f..4f, f)
      println("MS4-51b two inputs | $name | ${component(form)} | ${PerFrameProbeStats.lastCalls} calls | ${m.notBitwise} of ${m.points} not bitwise | max ${m.maxUlps} ULPs")
      assertTrue(m.maxUlps <= 8.0, "$name: ${m.maxUlps} ULPs, ${component(form)}")
      if (bitwise) assertEquals(0, m.notBitwise, "$name: ${component(form)}")
    }
  }

  @Test fun aLambdaThatUsesOneOfTwoReadsIsAFormOfThatOne() {
    val p = anim(0.3f)
    val q = anim(0.6f)
    // Both read, the second multiplied by zero: a function of the first only.
    val first = compile(perFrameFloat("p") { p.value + q.value * 0f })
    assertEquals(PerFrameComponent.PassThrough, component(first))
    // The second only.
    val second = compile(perFrameFloat("q") { p.value * 0f + q.value })
    assertEquals(PerFrameComponent.PassThrough, (component(second) as PerFrameComponent.OfSecond).inner)
    assertEquals(0.6f, second.eval2(0, 0.1f, 0.6f))
    assertEquals(0.9f, second.eval2(0, 0.7f, 0.9f))
    // Neither (both multiplied by zero): a constant.
    val none = compile(perFrameFloat("none") { p.value * 0f + q.value * 0f + 0.25f })
    assertEquals(0.25f, (component(none) as PerFrameComponent.Constant).value)
  }

  @Test fun aLambdaThatMixesTheTwoIsRefusedWithBothNamedAndTheFormsItKnows() {
    val p = anim(0.3f, label = "p")
    val q = anim(0.6f, label = "q")
    // (`p * q + p` is `p * (q + 1)`: a product, and a form; `p * q + p + q` is `(p + 1)(q + 1) - 1`, a shifted product, a form
    // since §37.4's shifted product; the others curve, branch or divide.)
    val mixes = listOf<Pair<String, (Float, Float) -> Float>>(
      "p * q + p * p" to { a, b -> a * b + a * a },
      "p / q" to { a, b -> a / (b + 0.5f) },
      "a branch on one input" to { a, b -> if (a > 0.5f) a * b else 1f - a * b },
      "a branch on the product" to { a, b -> if (a * b > 0.3f) 1f - a * b else a * b },
      "p * p * q" to { a, b -> a * a * b },
      "lerp(p, q, 0.3 + p)" to { a, b -> a + (b - a) * (0.3f + a) },
      "(p * q).coerceIn(0f, 0.2f)" to { a, b -> (a * b).coerceIn(0f, 0.2f) },
    )
    for ((name, f) in mixes) {
      PerFrameCache.clear()
      val e = assertFailsWith<PerFrameLambdaException>(name) { perFrameFloat("LinearProgressIndicator(progress = { … })") { f(p.value, q.value) } }
      val m = e.message!!
      assertTrue("two host values" in m && "'p'" in m && "'q'" in m, "$name: $m")
      println("MS4-51b two inputs | refused | $name | ${m.substringAfter("but ").take(110)}")
    }
    val sepFail = assertFailsWith<PerFrameLambdaException> { perFrameFloat("p") { maxOf(p.value, q.value) } }
    assertTrue("a sum" in sepFail.message!! && "a product" in sepFail.message!!, sepFail.message)
  }

  // --- a shifted or scaled product: `k + m * f(x) * g(y)` (design §37.4) ----------------------------------------------------

  @Test fun oneMinusAProductIsAShiftedProductAndBitForBit() {
    val s = swipe(progress = 0.4f)
    val fill = anim(0.8f, label = "fill")
    val form = perFrameFloat("LinearProgressIndicator(progress = { … })") { 1f - s.progress() * fill.value }
    val json = form.json as JsonObject
    assertEquals(2, json.getValue("v").jsonPrimitive.content.toInt())
    assertEquals("""[{"sprod":[1,-1,{"pass":true},{"pass":true}]}]""", json.getValue("out").toString())
    val c = compile(form)
    assertEquals(0.68f, c.fallback.single(), 1e-6f)
    val m = measure(c, 0, 0f..1f, 0f..1f) { p, q -> 1f - p * q }
    println("MS4-51b shifted product | 1f - progress * fill | ${PerFrameProbeStats.lastCalls} calls | ${m.points} points | ${m.notBitwise} not bitwise | max ${m.maxUlps} ULPs")
    assertEquals(0, m.notBitwise, "k + m * (a * b) is native's `1f - p * q` where m is -1: ${component(c)}")
  }

  @Test fun theOrderIsKPlusMTimesTheProductAndExactWhereMIsAPowerOfTwo() {
    // The host's own arithmetic, spelled out: multiply the parts, scale, then add.
    val c = PerFrameComponent.ShiftedProd(1f, -1f, PerFrameComponent.PassThrough, PerFrameComponent.PassThrough)
    for (p in listOf(0f, 0.1f, 0.3333333f, 0.9f, 1f)) {
      for (q in listOf(0f, 0.7f, 123.456f)) {
        assertEquals((1f + -1f * (p * q)).toRawBits(), c.eval2(p, q).toRawBits())
        assertEquals((1f - p * q).toRawBits(), c.eval2(p, q).toRawBits(), "negation and the add are exact: 1 + -z is 1 - z")
      }
    }
    // A power of two scales exactly, so `(0.5f * p) * q` is `0.5f * (p * q)` bit for bit and the form is bitwise.
    val half = PerFrameComponent.ShiftedProd(0.25f, 0.5f, PerFrameComponent.PassThrough, PerFrameComponent.PassThrough)
    for (p in listOf(0.1f, 0.3333333f, 0.9f)) {
      for (q in listOf(0.7f, 123.456f)) {
        assertEquals((0.25f + 0.5f * p * q).toRawBits(), half.eval2(p, q).toRawBits())
      }
    }
  }

  @Test fun shiftedAndScaledProductsStayWithinTheTolerance() {
    val p = anim(0.3f, label = "p")
    val q = anim(0.6f, label = "q")
    val cases = listOf<Triple<String, (Float, Float) -> Float, Boolean>>(
      Triple("1f - p * q", { a, b -> 1f - a * b }, true),
      Triple("1f - q * p", { a, b -> 1f - b * a }, true),
      Triple("0.25f + 0.5f * p * q", { a, b -> 0.25f + 0.5f * a * b }, true),
      Triple("0.2f + 0.7f * p * q", { a, b -> 0.2f + 0.7f * a * b }, false),
      Triple("2f - 3f * p * q", { a, b -> 2f - 3f * a * b }, false),
      Triple("p * q + p + q", { a, b -> a * b + a + b }, false),
      Triple("1f - (1f - p) * q", { a, b -> 1f - (1f - a) * b }, false),
      Triple("1f - p.coerceIn(0f, 1f) * q", { a, b -> 1f - a.coerceIn(0f, 1f) * b }, false),
      Triple("-p * q - 0.5f", { a, b -> -a * b - 0.5f }, false),
    )
    for ((name, f, bitwise) in cases) {
      PerFrameCache.clear()
      val form = compile(perFrameFloat(name) { f(p.value, q.value) })
      val m = measure(form, 0, 0f..1f, 0f..1f, f)
      println("MS4-51b shifted product | $name | ${component(form)} | ${PerFrameProbeStats.lastCalls} calls | ${m.notBitwise} of ${m.points} not bitwise | max ${m.maxUlps} ULPs")
      assertTrue(component(form) is PerFrameComponent.ShiftedProd, "$name: ${component(form)}")
      assertTrue(m.maxUlps <= 8.0, "$name: ${m.maxUlps} ULPs, ${component(form)}")
      if (bitwise) assertEquals(0, m.notBitwise, "$name: ${component(form)}")
    }
  }

  @Test fun aPlainProductIsAProductNotAShiftedOneWithNoShift() {
    // k = 0 and m = 1 is `Prod` (review of #512): the shifted form is for what needs a shift or a scale.
    val s = swipe(progress = 0.4f)
    val fill = anim(0.8f, label = "fill")
    val form = compile(perFrameFloat("p * q") { s.progress() * fill.value })
    assertTrue(component(form) is PerFrameComponent.Prod, "${component(form)}")
  }

  @Test fun aProductAtAProgressOfZeroWithAnOffsetIsStillFound() {
    val s = swipe(progress = 0f)
    val fill = anim(1f, label = "fill")
    val form = compile(perFrameFloat("p") { 1f - s.progress() * fill.value })
    assertTrue(component(form) is PerFrameComponent.ShiftedProd, "${component(form)}")
    assertEquals(0, measure(form, 0, 0f..1f, 0f..1f) { p, q -> 1f - p * q }.notBitwise)
  }

  @Test fun theShiftedProductIsRefusedByAHostThatDoesNotKnowIt() {
    // A host from main before this change decodes with the same closed decoder minus `sprod`: an unknown component kind is a
    // PerFrameFormException, so it draws `fb` (the value at rest) and reports once. The same decoder, asked for a kind it does not
    // know, says so.
    fun text(out: String) = """{"v":2,"in":$animIn,"in2":$animIn2,"out":$out,"fb":[1]}"""
    assertFailsWith<PerFrameFormException> { parse(text("""[{"sprodd":[1,-1,{"pass":true},{"pass":true}]}]""")).compile() }
    val ok = parse(text("""[{"sprod":[1,-1,{"pass":true},{"lines":[[2,0]]}]}]""")).compile()
    assertEquals(1f - 3f * (2f * 5f), ok.eval2(0, 3f, 5f))
    // Closed: a part count, a nested kind, an extra key, a non-finite or missing number, a form with one input.
    assertFailsWith<PerFrameFormException> { parse(text("""[{"sprod":[1,-1,{"pass":true}]}]""")).compile() }
    assertFailsWith<PerFrameFormException> { parse(text("""[{"sprod":[1,{"pass":true},{"pass":true},{"pass":true}]}]""")).compile() }
    assertFailsWith<PerFrameFormException> { parse(text("""[{"sprod":[1,-1,{"prod":[{"pass":true},{"pass":true}]},{"pass":true}]}]""")).compile() }
    assertFailsWith<PerFrameFormException> { parse(text("""[{"sprod":[1,-1,{"pass":true},{"pass":true}],"x":1}]""")).compile() }
    assertFailsWith<PerFrameFormException> { parse(text("""[{"sprod":[1e39,-1,{"pass":true},{"pass":true}]}]""")).compile() }
    assertFailsWith<PerFrameFormException> {
      parse("""{"v":2,"in":$animIn,"out":[{"sprod":[1,-1,{"pass":true},{"pass":true}]}],"fb":[1]}""").compile()
    }
  }

  @Test fun aLayerBlockWithAFadeOutIsOneFormWithAShiftedProduct() {
    val s = swipe(progress = 0.2f)
    val fill = anim(0.5f, label = "fill")
    val form = perFrameLayer("Modifier.graphicsLayer { … }", debug = true) { v ->
      v[LayerSlots.ALPHA] = 1f - s.progress() * fill.value
      v[LayerSlots.TRANSLATION_X] = s.progress() * fill.value * 160f
    }
    assertNotNull(form)
    val c = form.compile()
    assertTrue(c.components[0] is PerFrameComponent.ShiftedProd || c.components[1] is PerFrameComponent.ShiftedProd, c.components.toString())
    for (p in listOf(0f, 0.3f, 1f)) {
      for (a in listOf(0f, 0.5f, 1f)) {
        val alpha = c.components.indexOfFirst { it is PerFrameComponent.ShiftedProd }
        assertEquals((1f - p * a).toRawBits(), c.eval2(alpha, p, a).toRawBits())
      }
    }
  }

  @Test fun fourHostValuesAndAnOffsetOfTwoThatTruncatesAreRefused() {
    // (Three values and a rounded offset of two are forms since §37.4 (D) and (E): PerFrameThreeInputTest.)
    val p = anim(0.3f, label = "p")
    val q = anim(0.6f, label = "q")
    val r = anim(0.9f, label = "r")
    val s = anim(0.2f, label = "s")
    val four = assertFailsWith<PerFrameLambdaException> { perFrameFloat("p") { p.value * q.value * r.value * s.value } }
    assertTrue("reads 4 host values" in four.message!! && "A per-frame lambda may follow up to three host values" in four.message!!, four.message)
    // `toInt()` truncates; a rounded form is `roundToInt()`'s.
    val offset = assertFailsWith<PerFrameLambdaException> { perFrameIntOffset("Modifier.offset { … }") { IntOffset((p.value * q.value * 100f).toInt(), 0) } }
    assertTrue("Modifier.offset" in offset.message!!, offset.message)
  }

  @Test fun aSecondReadOnlyAtSomeInputsOfTheTwoIsRefused() {
    val p = anim(0.3f, label = "p")
    val q = anim(0.6f, label = "q")
    val r = anim(0.9f, label = "r")
    val e = assertFailsWith<PerFrameLambdaException> { perFrameFloat("p") { if (p.value + q.value < 5f) p.value * q.value else p.value * q.value * r.value } }
    // The branch is on `+`: at rest it takes the product; the third value is read at far inputs only.
    assertTrue("three host values" in e.message!! || "a branch" in e.message!!, e.message)
  }

  @Test fun aReleaseBuildDrawsTheValueAtRestAndReportsOnceForAMix() {
    PerFrameProbes.strictOverride = false
    val reports = ArrayList<String>()
    AnimationMismatches.reset()
    AnimationMismatches.sink = { reports += it }
    val p = anim(0.5f, label = "p")
    val q = anim(0.5f, label = "q")
    val form = compile(perFrameFloat("p") { p.value * q.value + p.value * p.value })
    assertNull(form.input)
    assertEquals(0.5f, form.fallback.single())
    assertEquals(1, reports.size, reports.toString())
  }

  @Test fun theFormIsRememberedAndAChangedTargetOfEitherInputProbesAgain() {
    val s = swipe(progress = 0.1f)
    val fill = anim(0.5f, label = "fill")
    val lambda: () -> Float = { s.progress() * fill.value }
    val first = perFrameFloat("p", lambda)
    val runs = PerFrameProbeStats.runs
    assertEquals(first, perFrameFloat("p", lambda))
    assertEquals(runs, PerFrameProbeStats.runs, "reused")
    // A changed label on the second animated reference (same target) re-probes: the form carries it.
    fill.handle.ref = AnimatedRef(fill.handle.id, null, label = "fill, renamed")
    perFrameFloat("p", lambda)
    assertEquals(runs + 1, PerFrameProbeStats.runs)
  }

  // --- the wire ----------------------------------------------------------------------------------------------------

  private fun parse(text: String) = PerFrameForm(Json.parseToJsonElement(text))

  private val animIn = """{"anim":{"id":1},"t":"f","to":1}"""
  private val animIn2 = """{"anim":{"id":2},"t":"f","to":1}"""

  @Test fun theDecoderReadsTheNewKindsAndStaysClosed() {
    val ok = parse("""{"v":2,"in":$animIn,"in2":$animIn2,"out":[{"prod":[{"pass":true},{"lines":[[2,1]]}]},{"sum":[{"k":3},{"pass":true}]},{"y":{"pass":true}}],"ctor":"Layer:alpha,translationX,scaleX","fb":[1,1,1]}""").compile()
    assertEquals(3, ok.components.size)
    assertEquals(18f, ok.eval2(0, 3f, 2.5f)) // x * (2y + 1)
    assertEquals(5.5f, ok.eval2(1, 3f, 2.5f)) // 3 + y
    assertEquals(2.5f, ok.eval2(2, 3f, 2.5f)) // y
  }

  @Test fun theDecoderRefusesWhatVersionOneAndOneInputDoNotKnow() {
    fun text(v: Int, input2: String = ""","in2":$animIn2""", out: String = """[{"prod":[{"pass":true},{"pass":true}]}]""", ctor: String = "", fb: String = "[1]") =
      """{"v":$v,"in":$animIn$input2,"out":$out$ctor,"fb":$fb}"""
    assertFailsWith<PerFrameFormException> { parse(text(1)).compile() }
    // A product in a form with one input.
    assertFailsWith<PerFrameFormException> { parse(text(2, input2 = "")).compile() }
    // `in2` without `in`.
    assertFailsWith<PerFrameFormException> { parse("""{"v":2,"in2":$animIn2,"out":[{"k":1}],"fb":[1]}""").compile() }
    // Nested kinds, a part count, an unknown key beside the kind, an UNROUNDED IntOffset component over two inputs (§37.4 (E) allows rounded ones).
    assertFailsWith<PerFrameFormException> { parse(text(2, out = """[{"prod":[{"sum":[{"k":1},{"k":2}]},{"pass":true}]}]""")).compile() }
    assertFailsWith<PerFrameFormException> { parse(text(2, out = """[{"prod":[{"pass":true}]}]""")).compile() }
    assertFailsWith<PerFrameFormException> { parse(text(2, out = """[{"prod":[{"pass":true},{"pass":true}],"x":1}]""")).compile() }
    assertFailsWith<PerFrameFormException> {
      parse(text(2, out = """[{"y":{"lines":[[1,0]],"r":true}},{"prod":[{"lines":[[1,0]]},{"pass":true}]}]""", ctor = ""","ctor":"IntOffset" """, fb = "[1,1]")).compile()
    }
    parse(text(2, out = """[{"y":{"lines":[[1,0]],"r":true}},{"rnd":{"prod":[{"lines":[[1,0]]},{"pass":true}]}}]""", ctor = ""","ctor":"IntOffset" """, fb = "[1,1]")).compile()
    // The old forms still decode.
    parse("""{"v":2,"in":$animIn,"out":[{"pass":true}],"fb":[1]}""").compile()
    parse("""{"v":1,"in":$animIn,"out":[{"pass":true}],"fb":[1]}""").compile()
  }

  // --- a layer block over two inputs ----------------------------------------------------------------------------------

  @Test fun aLayerBlockWithTwoHostValuesIsOneFormWithEachSetterOverItsInputs() {
    val s = swipe(progress = 0.2f)
    val anim = anim(0.5f, label = "slide")
    val form = perFrameLayer("Modifier.graphicsLayer { … }", debug = true) { v ->
      val p = s.progress()
      val a = anim.value
      v[LayerSlots.ALPHA] = p * a // both
      v[LayerSlots.TRANSLATION_X] = a * 100f // the animated value only
      v[LayerSlots.SCALE_X] = 1f - 0.5f * p // the field only
      v[LayerSlots.SCALE_Y] = 0.75f // a constant: not in the form
    }
    assertNotNull(form)
    val json = form.json as JsonObject
    assertEquals(2, json.getValue("v").jsonPrimitive.content.toInt())
    assertEquals("Layer:alpha,translationX,scaleX", json.getValue("ctor").jsonPrimitive.content)
    assertTrue("in2" in json, json.toString())
    val c = form.compile()
    assertEquals(PerFrameLayerForm.names(c.ctor), listOf("alpha", "translationX", "scaleX"))
    for (p in listOf(0f, 0.3f, 1f)) {
      for (a in listOf(0f, 0.5f, 1f)) {
        assertEquals(p * a, c.eval2(0, p, a))
        assertEquals(a * 100f, c.eval2(1, p, a), 1e-4f)
        assertEquals(1f - 0.5f * p, c.eval2(2, p, a), 1e-6f)
      }
    }
  }
}
