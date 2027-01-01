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
@file:OptIn(KeliverGeneratedApi::class, InternalCallApi::class)

package dev.keliver.compose.bench

import androidx.compose.runtime.State
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import dev.keliver.calls.compose.ui.graphics.drawscope.DrawScope
import dev.keliver.calls.compose.ui.graphics.drawscope.RecordingDrawScope
import dev.keliver.calls.runtime.CommandStack
import dev.keliver.calls.runtime.InternalCallApi
import dev.keliver.calls.runtime.recordFlat
import dev.keliver.compose.perframe.DrawingRun
import dev.keliver.compose.perframe.FlatRecording
import dev.keliver.compose.perframe.MovingDrawing
import dev.keliver.compose.perframe.PerFrameFixtures
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.drawscope.Stroke
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.serialization.json.JsonArray

/*
 * docs/MOVING_DRAWINGS.md, "Cost": what a drawing that follows an animation costs the guest, against the same drawing held still, in the
 * guest's real engine (QuickJsProfile.kt, `drawings=1`). One step is what the guest does in one frame, so a fit takes several.
 */
internal object MovingDrawingProfile {
  /** What a drawing reads: two numbers and a colour, each hooked when it is read. */
  private class Reads(val p: State<Float>, val q: State<Float>, val tint: State<Color>)

  private val cases = linkedMapOf<String, DrawScope.(Reads) -> Unit>(
    "ring" to { r ->
      drawArc(Color.LightGray, -90f, 360f, useCenter = false, style = Stroke(8f))
      drawArc(Color.Red, -90f, 360f * r.p.value, useCenter = false, style = Stroke(8f))
    },
    "ring-cut" to { r ->
      val p = r.p.value
      drawArc(Color.LightGray, -90f, 360f, useCenter = false, style = Stroke(8f))
      if (p > 0f) drawArc(if (p >= 0.9f) Color.Green else Color.Red, -90f, 360f * p, useCenter = false, style = Stroke(8f))
    },
    "needle" to { r ->
      val angle = (-135f + 270f * r.p.value) * PI.toFloat() / 180f
      drawLine(Color.Black, Offset(40f, 40f), Offset(40f + 32f * sin(angle), 40f - 32f * cos(angle)), strokeWidth = 4f)
    },
    "bars-30" to { r ->
      val p = r.p.value
      for (i in 0 until 30) drawRect(Color.Blue, Offset(i * 10f, 100f - p * (20f + i)), Size(8f, p * (20f + i)))
    },
    "bars-5-staggered" to { r ->
      val p = r.p.value
      for (i in 0 until 5) (p * 5f - i).coerceIn(0f, 1f).let { drawRect(Color.Blue, Offset(i * 10f, 100f - 40f * it), Size(8f, 40f * it)) }
    },
    "colour" to { r ->
      drawRoundRect(r.tint.value, size = Size(70f, 30f))
      drawRect(r.tint.value.copy(alpha = 0.5f), size = Size(70f, 30f))
    },
    "two-values" to { r -> drawCircle(Color.Red, radius = 28f * r.q.value, center = Offset(40f, 35f), style = Stroke(10f * r.p.value * r.q.value + 1f)) },
  )

  fun names(): String = cases.keys.joinToString(",")

  private var runs = 0
  private var drawing = MovingDrawing("")
  private var p: (Float) -> State<Float> = PerFrameFixtures.movingFloat()
  private var q: (Float) -> State<Float> = PerFrameFixtures.movingFloat()
  private var tint: (Color) -> State<Color> = PerFrameFixtures.movingColor()
  private var forth = false
  private var target = 0f
  private var frame = 0L
  private var later = false

  private class Run(private val block: DrawScope.(Reads) -> Unit, private val reads: Reads) : DrawingRun {
    override fun still(): JsonArray {
      runs++
      return RecordingDrawScope(CommandStack(Size(80f, 80f))).apply { block(reads) }.recorded
    }
    override fun trial(): JsonArray = still()
    override fun flat(into: FlatRecording) {
      runs++
      recordFlat(CommandStack(Size(80f, 80f)), into) { block(reads) }
    }
  }

  private fun record(block: DrawScope.(Reads) -> Unit, follow: Boolean): String {
    // `q` stands still: a drawing follows one value at a time.
    val run = Run(block, Reads(p(target), q(0.5f), tint(if (target > 0.5f) Color(0xFF1E88E5) else Color(0xFFE53935))))
    return (if (follow) drawing.record(block, run) { later = true } else drawing.still(debug = false) { run.still() }).toString()
  }

  /**
   * `<case>,still`: one recording of the still drawing. `<case>,fresh`: a new drawing at its first target (not to be timed). Then
   * `<case>,first`: its next target, which fits. `<case>,next`: a target inside the range known. Both begin a frame, and
   * `<case>,frame` is the next one, for as long as the result says `"later":true`.
   */
  fun run(arg: String): String {
    val block = cases.getValue(arg.substringBefore(','))
    runs = 0
    val step = arg.substringAfter(',')
    if (step != "frame") later = false
    frame += 16_000_000
    var chars = 0
    when (step) {
      "still" -> chars = record(block, follow = false).length
      "fresh" -> {
        drawing = MovingDrawing("")
        p = PerFrameFixtures.movingFloat()
        q = PerFrameFixtures.movingFloat()
        tint = PerFrameFixtures.movingColor()
        target = 0f
        record(block, follow = true)
        later = false
      }
      "first", "next" -> {
        forth = !forth
        target = if (step == "first") 1f else if (forth) 0.25f else 0.75f
        drawing.frame(frame)
        chars = record(block, follow = true).length
      }
      "frame" -> {
        later = drawing.frame(frame)
        if (!later) chars = record(block, follow = true).length
      }
      else -> error("unknown step $step")
    }
    return """{"runs":$runs,"chars":$chars,"later":${later && (step == "frame" || !drawing.idle)}}"""
  }
}
