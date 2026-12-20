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

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import dev.keliver.compose.animation.core.AnimatedRef
import dev.keliver.compose.animation.core.AnimationMismatches
import dev.keliver.compose.animation.core.FloatReadHandle
import dev.keliver.compose.animation.core.LoggedState
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.PerFrameForm
import dev.keliver.compose.wire.PerFrameFormException
import dev.keliver.compose.wire.PerFrameLayerForm
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

/**
 * MS4-51b slice 2b (design §37.2): `graphicsLayer { … }`'s layer-phase setters, probed by perturbation. [perFrameLayer] runs
 * a block that writes the setters' numbers; the form keeps the components that follow the input (a version-2 `Layer:` form)
 * and leaves the constant ones to the recorded commands.
 */
class PerFrameLayerTest {
  @BeforeTest fun debugBuild() {
    PerFrameProbes.strictOverride = true
  }

  @AfterTest fun followTheHost() {
    PerFrameProbes.strictOverride = null
    PerFrameProbes.pending.clear()
    AnimationMismatches.reset()
  }

  private fun anim(target: Float): LoggedState<Float> {
    val h = FloatReadHandle()
    h.ref = AnimatedRef(h.id, null, label = "fade")
    return LoggedState(target, h)
  }

  private fun form(a: LoggedState<Float>, block: (FloatArray, Float) -> Unit): PerFrameForm? =
    perFrameLayer("Modifier.graphicsLayer { … }", debug = true) { v -> block(v, a.value) }

  @Test fun aFollowedSetterIsALayerFormAndAConstantOneStaysInTheRecording() {
    val a = anim(1f)
    val form = form(a) { v, p ->
      v[LayerSlots.ALPHA] = p
      v[LayerSlots.SCALE_X] = 1f - 0.25f * p
      v[LayerSlots.SCALE_Y] = 0.5f // a constant: not in the form
      v[LayerSlots.TRANSLATION_X] = p * 100f + 8f
    }
    assertNotNull(form)
    val json = form.json as JsonObject
    assertEquals(2, json.getValue("v").jsonPrimitive.content.toInt(), "an output kind version 1 does not have is version 2")
    assertEquals("Layer:alpha,translationX,scaleX", json.getValue("ctor").jsonPrimitive.content)
    val c = form.compile()
    assertEquals(3, c.components.size)
    for (p in listOf(0f, 0.3f, 1f)) {
      assertEquals(p, c.eval(0, p))
      assertEquals(p * 100f + 8f, c.eval(1, p))
      assertEquals(1f - 0.25f * p, c.eval(2, p), 1e-6f)
    }
    assertEquals(listOf("alpha", "translationX", "scaleX"), PerFrameLayerForm.names(c.ctor))
    // The value at rest of each followed setter (the target 1): what the host draws if it cannot read the input.
    assertEquals(listOf(1f, 108f, 0.75f), c.fallback.toList())
  }

  @Test fun aBlockThatFollowsNothingSendsNoForm() {
    val a = anim(1f)
    assertNull(form(a) { v, _ -> v[LayerSlots.ALPHA] = 0.5f })
    // Reads the animated value but sets nothing from it: still no form.
    assertNull(form(a) { v, p -> if (p.isNaN()) v[LayerSlots.ALPHA] = 0f })
  }

  @Test fun theBlockIsRunOncePerInputNotOncePerSetter() {
    val a = anim(1f)
    var runs = 0
    form(a) { v, p ->
      runs++
      v[LayerSlots.ALPHA] = p
      v[LayerSlots.TRANSLATION_X] = p * 3f
      v[LayerSlots.TRANSLATION_Y] = p * 4f
      v[LayerSlots.ROTATION_Z] = p * 90f
    }
    println("MS4-51b layer probe | 4 setters | $runs block runs")
    // 8 setters × ~300 inputs would be 2 400 runs; the memo by input keeps it to about one component's worth.
    assertTrue(runs < 900, "$runs runs")
  }

  @Test fun aBranchOrTwoInputsAreRefusedWithTheLayerSite() {
    val a = anim(1f)
    val b = anim(2f)
    val branch = assertFailsWith<PerFrameLambdaException> { form(a) { v, p -> v[LayerSlots.ALPHA] = if (p > 0.5f) 1f else 0.2f } }
    assertTrue("Modifier.graphicsLayer { … }" in branch.message!!, branch.message)
    assertTrue("a branch" in branch.message!!, branch.message)
    // Two host values in a product is a form (PerFrameTwoInputTest); mixing them is refused.
    val two = assertFailsWith<PerFrameLambdaException> { form(a) { v, p -> v[LayerSlots.ALPHA] = p * b.value + p + b.value } }
    assertTrue("two host values" in two.message!!, two.message)
  }

  @Test fun aReleaseBuildReportsOnceAndSendsNoForm() {
    PerFrameProbes.strictOverride = false
    val a = anim(1f)
    val reports = ArrayList<String>()
    AnimationMismatches.sink = { reports += it }
    val f = form(a) { v, p -> v[LayerSlots.ALPHA] = p * p }
    assertNull(f)
    assertEquals(1, reports.size, reports.toString())
  }

  @Test fun theDecoderIsClosedForLayerForms() {
    fun json(v: Int, ctor: String, out: String = """[{"pass":true}]""", fb: String = "[1]") =
      PerFrameForm(
        kotlinx.serialization.json.Json.parseToJsonElement(
          """{"v":$v,"in":{"anim":{"id":1},"t":"f","to":1},"out":$out,"ctor":"$ctor","fb":$fb}""",
        ),
      )
    // Version 1 has no layer output.
    assertFailsWith<PerFrameFormException> { json(1, "Layer:alpha").compile() }
    // An unknown setter, a repeated one, and a count that does not match the setter list.
    assertFailsWith<PerFrameFormException> { json(2, "Layer:shadowElevation").compile() }
    assertFailsWith<PerFrameFormException> { json(2, "Layer:alpha,alpha", """[{"pass":true},{"pass":true}]""", "[1,1]").compile() }
    assertFailsWith<PerFrameFormException> { json(2, "Layer:alpha,scaleX").compile() }
  }

  // --- design §37.4 (A): the layer form in PerFrameCache and PerFrameBudget -------------------------------------------------

  private fun write(block: () -> Unit) = Snapshot.withMutableSnapshot(block)

  private fun collectReports(): MutableList<String> {
    val reports = mutableListOf<String>()
    AnimationMismatches.reset()
    AnimationMismatches.sink = { reports += it }
    return reports
  }

  /** What `graphicsLayer {}` does: one remembered probe per block instance; [runs] counts the block's own runs. */
  private fun remembered(block: Any, a: LoggedState<Float>, w: Float = 100f, h: Float = 50f, body: (FloatArray, Float) -> Unit): RememberedLayer<String> =
    perFrameLayerRemembered(block, "Modifier.graphicsLayer { … }", true, w, h) { probe ->
      val form = probe { v -> body(v, a.value) }
      "recorded at $w x $h: ${form?.json}"
    }

  @Test fun aBlockReusedAcrossFramesIsNotProbedAgain() {
    PerFrameCache.clear()
    PerFrameBudget.reset()
    val a = anim(1f)
    var runs = 0
    val block: (FloatArray, Float) -> Unit = { v, p ->
      runs++
      v[LayerSlots.ALPHA] = p
    }
    val first = remembered(block, a, body = block)
    assertNotNull(first.form)
    val afterFirst = runs
    assertTrue(afterFirst > 2, "the first probe runs the block at rest and at the probe values")
    // Frames later the caller recomposes with the same block instance: a lookup, no run, the same recording.
    repeat(10) {
      val again = remembered(block, a, body = block)
      assertEquals(first.value, again.value)
      assertEquals(first.form, again.form)
    }
    assertEquals(afterFirst, runs, "the remembered layer form is reused")
    assertEquals(1, PerFrameCache.size)
  }

  @Test fun aBlockProbesAgainWhenGuestStateItReadChangesOrItIsRecordedAtAnotherSize() {
    PerFrameCache.clear()
    PerFrameBudget.reset()
    val a = anim(1f)
    val strength = mutableStateOf(0.5f)
    var runs = 0
    val block: (FloatArray, Float) -> Unit = { v, p ->
      runs++
      v[LayerSlots.ALPHA] = p * strength.value
    }
    val before = remembered(block, a, body = block)
    val afterFirst = runs
    write { strength.value = 0.25f }
    val after = remembered(block, a, body = block)
    assertTrue(runs > afterFirst, "a changed state the block read probes it again")
    assertTrue(before.value != after.value, "and the recording follows")
    val rerun = runs
    remembered(block, a, body = block)
    assertEquals(rerun, runs, "no run once it is current")
    // A block recorded at another size is a first probe of that size (a block that reads `size` records again at the host's report).
    remembered(block, a, w = 200f, body = block)
    assertTrue(runs > rerun)
  }

  @Test fun aLayerBlockOverTheBudgetReportsOnceAsALambdaDoes() {
    PerFrameCache.clear()
    PerFrameBudget.reset()
    val reports = collectReports()
    var now = 0L
    val oldClock = PerFrameBudget.clock
    PerFrameBudget.clock = { now }
    try {
      val a = anim(1f)
      val drag = mutableStateOf(0f)
      val block: (FloatArray, Float) -> Unit = { v, p -> v[LayerSlots.ALPHA] = p * (1f - drag.value) }
      // 30 probes in a second, then a quiet second: within the budget.
      remembered(block, a, body = block)
      repeat(30) {
        write { drag.value = it / 100f }
        remembered(block, a, body = block)
        now += 16
      }
      now += 1000
      assertEquals(0, reports.size, reports.toString())
      // A guest state written every frame (60 a second): one report naming the layer site and the count.
      repeat(60) {
        write { drag.value = 0.4f + it / 1000f }
        remembered(block, a, body = block)
        now += 16
      }
      assertEquals(1, reports.size, reports.toString())
      assertTrue(reports[0].startsWith("Keliver: `Modifier.graphicsLayer { … }` was probed again 31 times within one second"), reports[0])
      // New instances of the block (a list composing its items) are first probes, never counted.
      repeat(100) {
        val other: (FloatArray, Float) -> Unit = { v, p -> v[LayerSlots.ALPHA] = p * (1f - drag.value) }
        remembered(other, a, body = other)
        now += 5
      }
      assertEquals(1, reports.size, reports.toString())
    } finally {
      PerFrameBudget.clock = oldClock
      PerFrameBudget.reset()
      PerFrameCache.clear()
    }
  }

  @Test fun theFormTravelsAsOneCommandAHostWithoutItSkips() {
    val a = anim(1f)
    val form = form(a) { v, p -> v[LayerSlots.ALPHA] = p }!!
    val command = PerFrameLayerForm.command(form)
    assertEquals(PerFrameLayerForm.COMMAND_TAG.toString(), (command as JsonObject).getValue("c").jsonPrimitive.content)
    assertEquals(form, PerFrameLayerForm.formOf(command))
    assertNull(PerFrameLayerForm.formOf(JsonObject(mapOf("c" to JsonPrimitive(850)))))
  }
}
