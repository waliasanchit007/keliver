@file:OptIn(KeliverGeneratedApi::class, InternalCallApi::class)

package dev.keliver.compose.bench

import androidx.compose.runtime.State
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import dev.keliver.calls.compose.ui.graphics.drawscope.DrawScope
import dev.keliver.calls.compose.ui.graphics.drawscope.RecordingDrawScope
import dev.keliver.calls.runtime.CommandStack
import dev.keliver.calls.runtime.InternalCallApi
import dev.keliver.compose.perframe.MovingDrawing
import dev.keliver.compose.perframe.PerFrameFixtures
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.drawscope.Stroke
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/*
 * docs/MOVING_DRAWINGS.md, "Cost": what a drawing that follows an animation costs the guest, against the same drawing held still, in the
 * guest's real engine (QuickJsProfile.kt, `drawings=1`). Each step is one recording and its text, as a widget sends it.
 */
internal object MovingDrawingProfile {
  private val cases = linkedMapOf<String, DrawScope.(Float) -> Unit>(
    "ring" to { p ->
      drawArc(Color.LightGray, -90f, 360f, useCenter = false, style = Stroke(8f))
      drawArc(Color.Red, -90f, 360f * p, useCenter = false, style = Stroke(8f))
    },
    "ring-cut" to { p ->
      drawArc(Color.LightGray, -90f, 360f, useCenter = false, style = Stroke(8f))
      if (p > 0f) drawArc(if (p >= 0.9f) Color.Green else Color.Red, -90f, 360f * p, useCenter = false, style = Stroke(8f))
    },
    "needle" to { p ->
      val angle = (-135f + 270f * p) * PI.toFloat() / 180f
      drawLine(Color.Black, Offset(40f, 40f), Offset(40f + 32f * sin(angle), 40f - 32f * cos(angle)), strokeWidth = 4f)
    },
    "bars-30" to { p -> for (i in 0 until 30) drawRect(Color.Blue, Offset(i * 10f, 100f - p * (20f + i)), Size(8f, p * (20f + i))) },
    "bars-5-staggered" to { p ->
      for (i in 0 until 5) (p * 5f - i).coerceIn(0f, 1f).let { drawRect(Color.Blue, Offset(i * 10f, 100f - 40f * it), Size(8f, 40f * it)) }
    },
  )

  fun names(): String = cases.keys.joinToString(",")

  private var runs = 0
  private var drawing = MovingDrawing("")
  private var value: (Float) -> State<Float> = PerFrameFixtures.movingFloat()
  private var forth = false

  private fun record(block: DrawScope.(Float) -> Unit, target: Float, follow: Boolean): String {
    val state = value(target)
    val once = {
      runs++
      RecordingDrawScope(CommandStack(Size(80f, 80f))).apply { block(state.value) }.recorded
    }
    return (if (follow) drawing.record({ once() }) { true } else drawing.still(debug = false) { once() }).toString()
  }

  /**
   * `<case>,still`: one recording of the still drawing. `<case>,fresh`: a new drawing at its first target (not to be timed). Then
   * `<case>,first`: its next target, which fits. `<case>,next`: a target inside the range known.
   */
  fun run(arg: String): String {
    val block = cases.getValue(arg.substringBefore(','))
    runs = 0
    val sent = when (val step = arg.substringAfter(',')) {
      "still" -> record(block, 1f, follow = false)
      "fresh" -> {
        drawing = MovingDrawing("")
        value = PerFrameFixtures.movingFloat()
        record(block, 0f, follow = true)
      }
      "first" -> record(block, 1f, follow = true)
      "next" -> {
        forth = !forth
        record(block, if (forth) 0.25f else 0.75f, follow = true)
      }
      else -> error("unknown step $step")
    }
    return """{"runs":$runs,"chars":${sent.length}}"""
  }
}
