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
@file:OptIn(ExperimentalTestApi::class, InternalCallApi::class)

package dev.keliver.calls.composeui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset as HostOffset
import androidx.compose.ui.geometry.Rect as HostRect
import androidx.compose.ui.geometry.Size as HostSize
import androidx.compose.ui.graphics.Brush as HostBrush
import androidx.compose.ui.graphics.Color as HostColor
import androidx.compose.ui.graphics.Path as HostPath
import androidx.compose.ui.graphics.StrokeCap as HostStrokeCap
import androidx.compose.ui.graphics.TileMode as HostTileMode
import androidx.compose.ui.graphics.drawscope.DrawScope as HostDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke as HostStroke
import androidx.compose.ui.graphics.drawscope.clipPath as hostClipPath
import androidx.compose.ui.graphics.drawscope.rotate as hostRotate
import androidx.compose.ui.graphics.drawscope.translate as hostTranslate
import androidx.compose.ui.graphics.drawscope.withTransform as hostWithTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.TextStyle as HostTextStyle
import androidx.compose.ui.text.drawText as hostDrawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp as hostSp
import dev.keliver.calls.compose.ui.geometry.Offset
import dev.keliver.calls.compose.ui.geometry.Rect
import dev.keliver.calls.compose.ui.geometry.Size
import dev.keliver.calls.compose.ui.graphics.Brush
import dev.keliver.calls.compose.ui.graphics.Path
import dev.keliver.calls.compose.ui.graphics.RecordingGraphicsLayerScope
import dev.keliver.calls.compose.ui.graphics.StrokeCap
import dev.keliver.calls.compose.ui.graphics.TileMode
import dev.keliver.calls.compose.ui.graphics.drawscope.DrawScope
import dev.keliver.calls.compose.ui.graphics.drawscope.RecordingContentDrawScope
import dev.keliver.calls.compose.ui.graphics.drawscope.RecordingDrawScope
import dev.keliver.calls.compose.ui.graphics.drawscope.Stroke
import dev.keliver.calls.compose.ui.graphics.drawscope.clipPath
import dev.keliver.calls.compose.ui.graphics.drawscope.rotate
import dev.keliver.calls.compose.ui.graphics.drawscope.translate
import dev.keliver.calls.compose.ui.graphics.drawscope.withTransform
import dev.keliver.calls.compose.ui.text.TextStyle
import dev.keliver.calls.compose.ui.text.drawText
import dev.keliver.calls.runtime.InternalCallApi
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.sp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray

/**
 * MS4-22 (G3), moved from #312's spike (docs/COMPOSE_GENERIC_MECHANISMS.md §1.3): a block written
 * against the guest's generated `DrawScope` is recorded, crosses as JSON text, and is replayed on the
 * host's real scope. The pixels equal Compose drawing the same source text directly, on the same host.
 *
 * Both drawings go on one canvas at one place, in turn: Skia dithers gradients and antialiases by device
 * position, so two canvases side by side differ by a few pixels even for one drawing (found in the spike;
 * MS4-33's goldens must do the same).
 */
class RecordedScopeTest {
  /** The host reports its size after layout; the guest records against it (100 x 100 px here). */
  private fun record(block: DrawScope.() -> Unit): JsonArray {
    val recorder = RecordingDrawScope(hostSize = Size(100f, 100f))
    recorder.block()
    // Through JSON text, as the protocol carries it.
    return Json.parseToJsonElement(recorder.recorded.toString()).jsonArray
  }

  /** The number of pixels in 100 x 100 that differ between [commands] replayed and [native] drawn. */
  private fun differing(commands: JsonArray, native: HostDrawScope.() -> Unit, nativeText: (HostDrawScope.(androidx.compose.ui.text.TextMeasurer) -> Unit)? = null): Int {
    var differing = 0
    runComposeUiTest {
      var replayed by mutableStateOf(true)
      setContent {
        CompositionLocalProvider(LocalDensity provides Density(1f)) {
          val measurer = rememberTextMeasurer()
          Canvas(Modifier.size(100.dp).testTag("canvas")) {
            if (replayed) {
              replayDrawScope(commands, measurer)
            } else if (nativeText != null) {
              nativeText(measurer)
            } else {
              native()
            }
          }
        }
      }
      val guest = onNodeWithTag("canvas").captureToImage().toPixelMap()
      replayed = false
      val host = onNodeWithTag("canvas").captureToImage().toPixelMap()
      assertEquals(100, guest.width)
      val where = mutableListOf<String>()
      for (x in 0 until guest.width) {
        for (y in 0 until guest.height) {
          if (guest[x, y] != host[x, y]) {
            differing++
            if (where.size < 10) where += "($x,$y) ${guest[x, y]} vs ${host[x, y]}"
          }
        }
      }
      if (differing > 0) println("differing: $where")
      // The drawing is not blank: a replay that drew nothing would equal a native that drew nothing.
      val colours = (0 until 100).flatMap { x -> (0 until 100).map { y -> host[x, y] } }
      val background = colours.groupingBy { it }.eachCount().maxBy { it.value }.key
      assertTrue(colours.count { it != background } > 150, "the drawing covers only ${colours.count { it != background }} pixels")
    }
    return differing
  }

  @Test fun primitivesAndGradientRect() {
    val commands = record {
      drawCircle(color = Color.Red, radius = minOf(size.width, size.height) / 3f) // center: the host's default (this.center)
      drawLine(color = Color.Blue, start = Offset(0f, 90f), end = Offset(size.width, 90f), strokeWidth = 6f, cap = StrokeCap.Round)
      drawRect(brush = Brush.linearGradient(listOf(Color.Green, Color.Yellow)), topLeft = Offset(5f, 5f), size = Size(20f, 20f))
      drawRect(color = Color.Black, topLeft = Offset(70f, 5f)) // size: the presence split, the host's this.size.offsetSize(topLeft)
      drawCircle(color = Color.Magenta, radius = 10f, center = Offset(80f, 60f), style = Stroke(width = 3f))
    }
    assertEquals(5, commands.size)
    val native: HostDrawScope.() -> Unit = {
      drawCircle(color = HostColor.Red, radius = size.minDimension / 3f)
      drawLine(color = HostColor.Blue, start = HostOffset(0f, 90f), end = HostOffset(size.width, 90f), strokeWidth = 6f, cap = HostStrokeCap.Round)
      drawRect(brush = HostBrush.linearGradient(listOf(HostColor.Green, HostColor.Yellow)), topLeft = HostOffset(5f, 5f), size = HostSize(20f, 20f))
      drawRect(color = HostColor.Black, topLeft = HostOffset(70f, 5f))
      drawCircle(color = HostColor.Magenta, radius = 10f, center = HostOffset(80f, 60f), style = HostStroke(width = 3f))
    }
    assertEquals(0, differing(commands, native), "differing pixels")
  }

  @Test fun gradients() {
    val commands = record {
      drawRect(brush = Brush.linearGradient(listOf(Color.Red, Color.Blue), start = Offset(0f, 0f), end = Offset(100f, 100f), tileMode = TileMode.Mirror), size = Size(50f, 50f))
      drawCircle(brush = Brush.radialGradient(listOf(Color.White, Color.Black), center = Offset(75f, 75f), radius = 25f), radius = 25f, center = Offset(75f, 75f))
      drawRect(brush = Brush.sweepGradient(listOf(Color.Cyan, Color.Magenta, Color.Yellow), center = Offset(25f, 75f)), topLeft = Offset(0f, 50f), size = Size(50f, 50f), alpha = 0.8f)
    }
    val native: HostDrawScope.() -> Unit = {
      drawRect(brush = HostBrush.linearGradient(listOf(HostColor.Red, HostColor.Blue), start = HostOffset(0f, 0f), end = HostOffset(100f, 100f), tileMode = HostTileMode.Mirror), size = HostSize(50f, 50f))
      drawCircle(brush = HostBrush.radialGradient(listOf(HostColor.White, HostColor.Black), center = HostOffset(75f, 75f), radius = 25f), radius = 25f, center = HostOffset(75f, 75f))
      drawRect(brush = HostBrush.sweepGradient(listOf(HostColor.Cyan, HostColor.Magenta, HostColor.Yellow), center = HostOffset(25f, 75f)), topLeft = HostOffset(0f, 50f), size = HostSize(50f, 50f), alpha = 0.8f)
    }
    assertEquals(0, differing(commands, native), "differing pixels")
  }

  @Test fun paths() {
    val commands = record {
      val triangle = Path()
      triangle.moveTo(10f, 10f)
      triangle.lineTo(60f, 10f)
      triangle.cubicTo(70f, 20f, 70f, 40f, 40f, 60f)
      triangle.close()
      drawPath(triangle, color = Color.Red)
      val outline = Path()
      outline.addRect(Rect(55f, 55f, 95f, 95f))
      outline.addOval(Rect(60f, 60f, 90f, 90f))
      drawPath(outline, color = Color.Blue, style = Stroke(width = 2f))
      val shifted = Path()
      shifted.addPath(triangle, Offset(30f, 30f))
      drawPath(shifted, brush = Brush.linearGradient(listOf(Color.Green, Color.Yellow)), alpha = 0.5f)
    }
    val native: HostDrawScope.() -> Unit = {
      val triangle = HostPath()
      triangle.moveTo(10f, 10f)
      triangle.lineTo(60f, 10f)
      triangle.cubicTo(70f, 20f, 70f, 40f, 40f, 60f)
      triangle.close()
      drawPath(triangle, color = HostColor.Red)
      val outline = HostPath()
      outline.addRect(HostRect(55f, 55f, 95f, 95f))
      outline.addOval(HostRect(60f, 60f, 90f, 90f))
      drawPath(outline, color = HostColor.Blue, style = HostStroke(width = 2f))
      val shifted = HostPath()
      shifted.addPath(triangle, HostOffset(30f, 30f))
      drawPath(shifted, brush = HostBrush.linearGradient(listOf(HostColor.Green, HostColor.Yellow)), alpha = 0.5f)
    }
    assertEquals(0, differing(commands, native), "differing pixels")
  }

  @Test fun arcs() {
    val commands = record {
      drawArc(color = Color.Red, startAngle = 0f, sweepAngle = 120f, useCenter = true, size = Size(60f, 60f))
      drawArc(color = Color.Blue, startAngle = 30f, sweepAngle = 200f, useCenter = false, topLeft = Offset(40f, 40f), size = Size(50f, 50f), style = Stroke(width = 4f, cap = StrokeCap.Round))
      drawArc(brush = Brush.sweepGradient(listOf(Color.Green, Color.Yellow, Color.Green)), startAngle = -90f, sweepAngle = 270f, useCenter = true, topLeft = Offset(50f, 0f), size = Size(40f, 40f))
    }
    val native: HostDrawScope.() -> Unit = {
      drawArc(color = HostColor.Red, startAngle = 0f, sweepAngle = 120f, useCenter = true, size = HostSize(60f, 60f))
      drawArc(color = HostColor.Blue, startAngle = 30f, sweepAngle = 200f, useCenter = false, topLeft = HostOffset(40f, 40f), size = HostSize(50f, 50f), style = HostStroke(width = 4f, cap = HostStrokeCap.Round))
      drawArc(brush = HostBrush.sweepGradient(listOf(HostColor.Green, HostColor.Yellow, HostColor.Green)), startAngle = -90f, sweepAngle = 270f, useCenter = true, topLeft = HostOffset(50f, 0f), size = HostSize(40f, 40f))
    }
    assertEquals(0, differing(commands, native), "differing pixels")
  }

  /** `drawText`'s `TextMeasurer` is the host's: the guest does not pass one, and the replay is given the host's. */
  @Test fun text() {
    val commands = record {
      drawText("Hello", topLeft = Offset(4f, 4f), style = TextStyle(color = Color.Black, fontSize = 20.sp))
      drawText("Keliver", topLeft = Offset(4f, 40f))
    }
    val nativeText: HostDrawScope.(androidx.compose.ui.text.TextMeasurer) -> Unit = { m ->
      hostDrawText(m, "Hello", topLeft = HostOffset(4f, 4f), style = HostTextStyle(color = HostColor.Black, fontSize = 20.hostSp))
      hostDrawText(m, "Keliver", topLeft = HostOffset(4f, 40f))
    }
    assertEquals(0, differing(commands, {}, nativeText), "differing pixels")
  }

  @Test fun nestedBlocks() {
    val commands = record {
      translate(left = 10f, top = 20f) {
        drawRect(color = Color.Red, size = Size(30f, 30f))
        rotate(degrees = 45f) { drawRect(color = Color.Blue, size = Size(20f, 20f)) }
      }
      val clip = Path()
      clip.addOval(Rect(50f, 50f, 100f, 100f))
      clipPath(clip) { drawRect(color = Color.Green, topLeft = Offset(40f, 40f), size = Size(60f, 60f)) }
      withTransform({
        translate(5f, 60f)
        scale(0.5f, 0.5f)
      }, { drawCircle(color = Color.Magenta, radius = 20f, center = Offset(20f, 20f)) })
    }
    val native: HostDrawScope.() -> Unit = {
      hostTranslate(left = 10f, top = 20f) {
        drawRect(color = HostColor.Red, size = HostSize(30f, 30f))
        hostRotate(degrees = 45f) { drawRect(color = HostColor.Blue, size = HostSize(20f, 20f)) }
      }
      val clip = HostPath()
      clip.addOval(HostRect(50f, 50f, 100f, 100f))
      hostClipPath(clip) { drawRect(color = HostColor.Green, topLeft = HostOffset(40f, 40f), size = HostSize(60f, 60f)) }
      hostWithTransform({
        translate(5f, 60f)
        scale(0.5f, 0.5f)
      }, { drawCircle(color = HostColor.Magenta, radius = 20f, center = HostOffset(20f, 20f)) })
    }
    assertEquals(0, differing(commands, native), "differing pixels")
  }

  /** `drawWithContent`: the recorded `drawContent()` draws the real content, between the guest's own drawing. */
  @Test fun drawWithContent() {
    val recorder = RecordingContentDrawScope(hostSize = Size(100f, 100f))
    recorder.drawRect(color = Color.Yellow, size = Size(100f, 50f))
    recorder.drawContent()
    recorder.drawCircle(color = Color.Red, radius = 10f, center = Offset(50f, 50f))
    val commands = Json.parseToJsonElement(recorder.recorded.toString()).jsonArray
    assertEquals(3, commands.size)
    val shot = mutableListOf<Boolean>()
    for (replayed in listOf(true, false)) {
      runComposeUiTest {
        setContent {
          CompositionLocalProvider(LocalDensity provides Density(1f)) {
            val m = Modifier.size(100.dp).testTag("box").background(HostColor.Blue)
            if (replayed) {
              androidx.compose.foundation.layout.Box(m.drawWithContent { replayContentDrawScope(commands) })
            } else {
              androidx.compose.foundation.layout.Box(
                m.drawWithContent {
                  drawRect(color = HostColor.Yellow, size = HostSize(100f, 50f))
                  drawContent()
                  drawCircle(color = HostColor.Red, radius = 10f, center = HostOffset(50f, 50f))
                },
              )
            }
          }
        }
        val map = onNodeWithTag("box").captureToImage().toPixelMap()
        // Order matters: the yellow is under the content (the blue background) only where the content is not drawn.
        // The content is the box's own (empty), so blue is drawn by `background` before drawWithContent's block.
        shot += map[50, 50] == HostColor.Red
        lastCapture = (0 until 100).flatMap { x -> (0 until 100).map { y -> map[x, y] } }
      }
      if (replayed) guestCapture = lastCapture else assertEquals(lastCapture, guestCapture, "differing pixels")
    }
    assertEquals(listOf(true, true), shot)
  }

  private var lastCapture: List<HostColor> = emptyList()
  private var guestCapture: List<HostColor> = emptyList()

  /** `graphicsLayer {}`: recorded setters replayed on the host's `GraphicsLayerScope`; a layer-phase read is an error stub. */
  @Test fun graphicsLayer() {
    val recorder = RecordingGraphicsLayerScope(hostSize = Size(100f, 100f))
    recorder.scaleX = 0.5f
    recorder.rotationZ = 30f
    recorder.alpha = 0.5f
    recorder.translationX = 10f
    val commands = Json.parseToJsonElement(recorder.recorded.toString()).jsonArray
    assertEquals(4, commands.size)
    val maps = mutableListOf<List<HostColor>>()
    for (replayed in listOf(true, false)) {
      runComposeUiTest {
        setContent {
          CompositionLocalProvider(LocalDensity provides Density(1f)) {
            val m = if (replayed) {
              Modifier.graphicsLayer { replayGraphicsLayerScope(commands) }
            } else {
              Modifier.graphicsLayer {
                scaleX = 0.5f
                rotationZ = 30f
                alpha = 0.5f
                translationX = 10f
              }
            }
            androidx.compose.foundation.layout.Box(Modifier.size(100.dp)) {
              androidx.compose.foundation.layout.Box(m.size(60.dp).testTag("layer").background(HostColor.Red))
            }
          }
        }
        val map = onNodeWithTag("layer").captureToImage().toPixelMap()
        maps += (0 until map.width).flatMap { x -> (0 until map.height).map { y -> map[x, y] } }
      }
    }
    assertEquals(maps[1], maps[0], "differing pixels")
  }

  /**
   * Bytes per frame for a typical Canvas (a gauge: track arc, value arc, needle, label-free), as the
   * protocol carries it (JSON text). A frame is one recording of the whole block; the guest re-records
   * and re-sends only when state the block reads changes or the host reports a new size.
   */
  @Test fun bytesPerFrame() {
    val bytes = record {
      drawArc(color = Color.Gray, startAngle = 135f, sweepAngle = 270f, useCenter = false, topLeft = Offset(10f, 10f), size = Size(80f, 80f), style = Stroke(width = 8f, cap = StrokeCap.Round))
      drawArc(color = Color.Red, startAngle = 135f, sweepAngle = 180f, useCenter = false, topLeft = Offset(10f, 10f), size = Size(80f, 80f), style = Stroke(width = 8f, cap = StrokeCap.Round))
      drawLine(color = Color.Blue, start = Offset(50f, 50f), end = Offset(80f, 30f), strokeWidth = 3f)
      drawCircle(color = Color.Blue, radius = 5f, center = Offset(50f, 50f))
    }.toString().encodeToByteArray().size
    println("bytes per frame (4 commands): $bytes")
    assertTrue(bytes < 1500, "a gauge frame is $bytes bytes")
  }

  /** The comparison itself can fail: a native drawing one pixel off differs. */
  @Test fun theComparisonDetectsADifference() {
    val commands = record { drawRect(color = Color.Red, topLeft = Offset(10f, 10f), size = Size(40f, 40f)) }
    val native: HostDrawScope.() -> Unit = { drawRect(color = HostColor.Red, topLeft = HostOffset(11f, 10f), size = HostSize(40f, 40f)) }
    assertTrue(differing(commands, native) > 0)
  }

  /** The commands cross with the lock's tags: a tag never changes (values.lock.json is append-only). */
  @Test fun wireShape() {
    val commands = record {
      drawRect(color = Color.Red)
      translate(left = 1f) { drawRect(color = Color.Blue, topLeft = Offset(1f, 2f)) }
    }
    val rect = commands[0].let { it as kotlinx.serialization.json.JsonObject }
    assertTrue("c" in rect && "a" in rect)
    val nested = commands[1] as kotlinx.serialization.json.JsonObject
    assertTrue("b" in nested && "block" in (nested["b"] as kotlinx.serialization.json.JsonObject))
    // The unpassed defaults are left out of the wire: a Compose default is the host's to evaluate.
    assertEquals(setOf("color"), (rect["a"] as kotlinx.serialization.json.JsonObject).keys)
  }
}
