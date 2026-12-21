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

package dev.keliver.compose.gatea.profile

import dev.keliver.compose.perframe.LayerSlots
import dev.keliver.compose.perframe.PerFrameFixtures
import dev.keliver.compose.perframe.PerFrameProbeStats
import dev.keliver.compose.perframe.perFrameFloat
import dev.keliver.compose.perframe.perFrameIntOffset
import dev.keliver.compose.perframe.perFrameLayer
import dev.keliver.compose.ui.unit.IntOffset
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.PerFrameForm
import kotlin.math.abs
import kotlin.math.roundToInt

/*
 * MS4-51b slice 2b (docs/COMPOSE_GENERATOR_DESIGN.md §37.2): the QuickJS check of the per-frame probe. The probe and the forms
 * it recognises run here in the guest's real engine (QuickJsProfile.kt `perframe=1`, in Zipline's QuickJS): `probe` runs one
 * case's probe (the harness times it on the JVM's clock) and `verify` evaluates the recognised form as a host does, against
 * the lambda's own arithmetic over a dense sweep, as the unit tests do on Node. Kotlin/JS computes `Float` arithmetic in
 * `Double`, so `p * 0.3f + 0.1f` rounds once where the host's `Float` multiply and add round twice (§37's QuickJS item): the
 * check is that the form still reproduces the lambda within the tolerance (4 ULPs of the largest term; a rounded form one
 * off only near a half).
 */
internal object PerFrameProbeProfile {
  /** One lambda: how to probe it, and the lambda's own result for an input (the reference), per output component. */
  private class Case(
    val name: String,
    val rounded: Boolean,
    val probe: (salt: Float) -> PerFrameForm,
    val reference: (x: Float) -> FloatArray,
    /** How many host values the lambda reads (design §37.4): 1, 2 or 3; a reference over several is [reference3]. */
    val inputs: Int = 1,
    val reference3: (x: Float, y: Float, z: Float) -> FloatArray = { x, _, _ -> reference(x) },
    /** A rounded case's unrounded values (Doubles): a result may differ by one Int only where the exact value is near a half. */
    val exact: ((x: Float, y: Float, z: Float) -> DoubleArray)? = null,
  )

  private val p = PerFrameFixtures.animatedFloat(0.8f, "p")
  private val q = PerFrameFixtures.animatedFloat(0.6f, "q")
  private val r = PerFrameFixtures.animatedFloat(0.9f, "r")

  // Each probe's lambda captures `salt` (0 when used: `x + 0f * salt` is x, so the form does not change), so every call is a new
  // lambda instance and the probe's remembered-lambda cache never answers.
  private val cases = listOf(
    Case(
      "pass", rounded = false,
      probe = { s -> perFrameFloat("progress", { p.value + 0f * s }) },
      reference = { x -> floatArrayOf(x) },
    ),
    Case(
      "affine", rounded = false,
      probe = { s -> perFrameFloat("progress", { p.value * 0.3f + 0.1f + 0f * s }) },
      reference = { x -> floatArrayOf(x * 0.3f + 0.1f) },
    ),
    Case(
      "lerp", rounded = false,
      probe = { s -> perFrameFloat("progress", { 0.2f + (0.9f - 0.2f) * p.value + 0f * s }) },
      reference = { x -> floatArrayOf(0.2f + (0.9f - 0.2f) * x) },
    ),
    Case(
      "clamp", rounded = false,
      probe = { s -> perFrameFloat("progress", { (1f - p.value).coerceIn(0f, 1f) + 0f * s }) },
      reference = { x -> floatArrayOf((1f - x).coerceIn(0f, 1f)) },
    ),
    Case(
      "offset", rounded = true,
      probe = { s -> perFrameIntOffset("offset") { IntOffset((p.value * 120f + 0f * s).roundToInt(), 8) } },
      reference = { x -> floatArrayOf((x * 120f).roundToInt().toFloat(), 8f) },
      exact = { x, _, _ -> doubleArrayOf(x.toDouble() * 120.0, 8.0) },
    ),
    Case(
      "layer", rounded = false,
      probe = { s ->
        perFrameLayer("graphicsLayer", true) { v ->
          v[LayerSlots.ALPHA] = 1f - 0.7f * p.value + 0f * s
          v[LayerSlots.TRANSLATION_X] = p.value * 120f
          v[LayerSlots.ROTATION_Z] = p.value * 45f
        }!!
      },
      reference = { x -> floatArrayOf(1f - 0.7f * x, x * 120f, x * 45f) },
    ),
    // MS4-51b remainder (design §37.4 (D), (E)): three host values in one lambda and in one layer block, and an offset over two.
    Case(
      "layer3", rounded = false, inputs = 3,
      probe = { s ->
        perFrameLayer("graphicsLayer", true) { v ->
          v[LayerSlots.TRANSLATION_X] = -p.value * q.value * 100f + 0f * s
          v[LayerSlots.SCALE_X] = q.value
          v[LayerSlots.ROTATION_Z] = r.value * 45f
        }!!
      },
      reference = { x -> floatArrayOf(x) },
      reference3 = { x, y, z -> floatArrayOf(-x * y * 100f, y, z * 45f) },
    ),
    Case(
      "offset2", rounded = true, inputs = 2,
      probe = { s -> perFrameIntOffset("offset") { IntOffset((p.value * q.value * 120f + 0f * s).roundToInt(), 8) } },
      reference = { x -> floatArrayOf(x) },
      reference3 = { x, y, _ -> floatArrayOf((x * y * 120f).roundToInt().toFloat(), 8f) },
      exact = { x, y, _ -> doubleArrayOf(x.toDouble() * y * 120.0, 8.0) },
    ),
    // A shifted product with an offset that is not a round number (review of #523): fitted against a dense set, not a median.
    Case(
      "offsetk", rounded = true, inputs = 2,
      probe = { s -> perFrameIntOffset("offset") { IntOffset((123.4f - p.value * q.value * 40f * 0.5f + 0f * s).roundToInt(), 8) } },
      reference = { x -> floatArrayOf(x) },
      reference3 = { x, y, _ -> floatArrayOf((123.4f - x * y * 40f * 0.5f).roundToInt().toFloat(), 8f) },
      exact = { x, y, _ -> doubleArrayOf(123.4 - x.toDouble() * y * 20.0, 8.0) },
    ),
  )

  private var salt = 0f

  fun names(): String = cases.joinToString(",") { it.name }

  /** `<case>,probe` runs the probe once; `<case>,verify` checks the recognised form against the lambda. */
  fun run(arg: String): String {
    val case = cases.first { it.name == arg.substringBefore(',') }
    return when (val step = arg.substringAfter(',')) {
      "probe" -> {
        // A different salt each call is a new lambda instance; 0f * salt stays 0 for any finite salt.
        salt += 1f
        val form = case.probe(salt)
        """{"case":"${case.name}","calls":${PerFrameProbeStats.lastCalls},"bytes":${form.json.toString().length}}"""
      }
      // A first open: the remembered forms are forgotten first (design §37.5); `probe` is the next open, answered from them.
      "cold" -> {
        PerFrameProbeStats.memoClear()
        salt += 1f
        val form = case.probe(salt)
        """{"case":"${case.name}","calls":${PerFrameProbeStats.lastCalls},"bytes":${form.json.toString().length}}"""
      }
      "verify" -> verify(case)
      // The parts of a probe (design §37.5): totals over `n` probes with the cost accounting on; the harness divides.
      else -> if (step.startsWith("phases")) {
        val n = step.removePrefix("phases").ifEmpty { "10" }.toInt()
        PerFrameProbeStats.phaseReset()
        PerFrameProbeStats.profiling = true
        try {
          repeat(n) {
            PerFrameProbeStats.memoClear()
            salt += 1f
            case.probe(salt)
          }
        } finally {
          PerFrameProbeStats.profiling = false
        }
        """{"case":"${case.name}","n":$n,"parts":${PerFrameProbeStats.phaseReport()}}"""
      } else {
        error("perframe: unknown step '$step' (probe, verify, phases<n>)")
      }
    }
  }

  private fun verify(case: Case): String {
    // In full: the form the recogniser makes (the same bytes as before the remembered forms, which the harness's log shows).
    PerFrameProbeStats.memoClear()
    val form = case.probe(0f)
    val calls = PerFrameProbeStats.lastCalls
    // The next open must give the same form from the memory, with fewer calls.
    val again = case.probe(0f)
    check(again.json.toString() == form.json.toString()) { "perframe ${case.name}: the remembered form differs from the recognised one" }
    check(PerFrameProbeStats.memoHits >= 1) { "perframe ${case.name}: the second probe did not use the remembered form: ${PerFrameProbeStats.memoLastMiss}" }
    PerFrameProbeStats.memoClear()
    val compiled = form.compile()
    if (case.inputs > 1) return verifyMany(case, form, compiled, calls)
    val xs = ArrayList<Float>()
    for (i in 0..1000) xs += -0.5f + 2f * i / 1000f
    var x = 1e-3f
    while (x < 1e7f) {
      xs += x
      xs += -x
      x *= 1.7f
    }
    var maxUlps = 0.0
    var off = 0
    var bad = 0
    for (x in xs) {
      // A rounded result beyond 2^24 is not a whole number in a Float (design §37: Int constants beyond 2^24): not compared.
      if (case.rounded && abs(x) > 1e5f) continue
      val ref = case.reference(x)
      for (k in ref.indices) {
        val host = compiled.eval(k, x)
        if (host == ref[k]) continue
        val term = maxOf(abs(host), abs(ref[k]), 1f)
        if (case.rounded) {
          off++
          maxUlps = maxOf(maxUlps, abs(host - ref[k]).toDouble())
          // The JVM tests' rule: one Int off, and only where the exact value is near a half.
          if (!nearHalfOff(case, x, 0f, 0f, k, host, ref[k])) bad++
        } else {
          maxUlps = maxOf(maxUlps, (abs(host - ref[k]) / floatUlp(term)).toDouble())
        }
      }
    }
    val ok = if (case.rounded) bad == 0 else maxUlps <= 4.0
    return """{"case":"${case.name}","ok":$ok,"maxUlps":$maxUlps,"differing":$off,"notNearHalf":$bad,"inputs":${xs.size},"calls":$calls,"form":${jsonString(form.json.toString())}}"""
  }

  /** A form over two or three inputs against the lambda's arithmetic on a grid of the inputs (usual ranges, and beyond them). */
  private fun verifyMany(case: Case, form: PerFrameForm, compiled: dev.keliver.compose.wire.CompiledPerFrameForm, calls: Int): String {
    val axis = List(11) { -0.2f + 1.4f * it / 10f }
    var maxUlps = 0.0
    var off = 0
    var bad = 0
    var n = 0
    for (x in axis) {
      for (y in axis) {
        for (z in if (case.inputs == 3) axis else listOf(0f)) {
          n++
          val ref = case.reference3(x, y, z)
          for (k in ref.indices) {
            val host = when {
              case.inputs == 3 -> compiled.eval3(k, x, y, z)
              case.rounded -> compiled.evalInt2(k, x, y).toFloat()
              else -> compiled.eval2(k, x, y)
            }
            if (host == ref[k]) continue
            if (case.rounded) {
              off++
              maxUlps = maxOf(maxUlps, abs(host - ref[k]).toDouble())
              if (!nearHalfOff(case, x, y, z, k, host, ref[k])) bad++
            } else {
              maxUlps = maxOf(maxUlps, (abs(host - ref[k]) / floatUlp(maxOf(abs(host), abs(ref[k]), 1f))).toDouble())
            }
          }
        }
      }
    }
    val ok = if (case.rounded) bad == 0 else maxUlps <= 4.0
    return """{"case":"${case.name}","ok":$ok,"maxUlps":$maxUlps,"differing":$off,"notNearHalf":$bad,"inputs":$n,"calls":$calls,"form":${jsonString(form.json.toString())}}"""
  }

  /** Whether a rounded result that differs from the lambda's is one Int off AND its exact value is within 1e-3 of a half. */
  private fun nearHalfOff(case: Case, x: Float, y: Float, z: Float, k: Int, host: Float, ref: Float): Boolean {
    val exact = case.exact?.invoke(x, y, z)?.get(k) ?: return false
    if (abs(host - ref) != 1f) return false
    val frac = exact - kotlin.math.floor(exact)
    return abs(frac - 0.5) <= 1e-3
  }

  /** One `Float` ULP at [x] (Kotlin/JS has no `Float.ulp`). */
  private fun floatUlp(x: Float): Float {
    val bits = abs(x).toRawBits()
    return Float.fromBits(bits + 1) - Float.fromBits(bits)
  }

  private fun jsonString(s: String): String = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
}
