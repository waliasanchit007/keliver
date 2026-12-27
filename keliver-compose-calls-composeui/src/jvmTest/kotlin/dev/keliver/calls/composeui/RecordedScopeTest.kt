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
@file:OptIn(ExperimentalTestApi::class, InternalCallApi::class, KeliverExperimentalApi::class, KeliverGeneratedApi::class)

package dev.keliver.calls.composeui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape as HostCircleShape
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Offset as HostOffset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Rect as HostRect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Size as HostSize
import androidx.compose.ui.graphics.BlendMode as HostBlendMode
import androidx.compose.ui.graphics.Brush as HostBrush
import androidx.compose.ui.graphics.Color as HostColor
import androidx.compose.ui.graphics.ColorFilter as HostColorFilter
import androidx.compose.ui.graphics.Path as HostPath
import androidx.compose.ui.graphics.PathEffect as HostPathEffect
import androidx.compose.ui.graphics.PathFillType as HostPathFillType
import androidx.compose.ui.graphics.SolidColor as HostSolidColor
import androidx.compose.ui.graphics.StrokeCap as HostStrokeCap
import androidx.compose.ui.graphics.StrokeJoin as HostStrokeJoin
import androidx.compose.ui.graphics.TileMode as HostTileMode
import androidx.compose.ui.graphics.drawscope.DrawScope as HostDrawScope
import androidx.compose.ui.graphics.drawscope.Fill as HostFill
import androidx.compose.ui.graphics.drawscope.Stroke as HostStroke
import androidx.compose.ui.graphics.drawscope.clipPath as hostClipPath
import androidx.compose.ui.graphics.drawscope.clipRect as hostClipRect
import androidx.compose.ui.graphics.drawscope.inset as hostInset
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
import androidx.compose.ui.text.font.FontWeight as HostFontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDecoration as HostTextDecoration
import androidx.compose.ui.text.style.TextOverflow as HostTextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp as hostSp
import dev.keliver.calls.compose.ui.graphics.Path
import dev.keliver.calls.compose.ui.graphics.RecordingGraphicsLayerScope
import dev.keliver.calls.compose.ui.graphics.drawscope.RecordingContentDrawScope
import dev.keliver.calls.compose.ui.graphics.drawscope.RecordingDrawScope
import dev.keliver.calls.runtime.CommandStack
import dev.keliver.calls.runtime.InternalCallApi
import dev.keliver.calls.runtime.leaveOutFailedCommands
import dev.keliver.compose.KeliverExperimentalApi
import dev.keliver.compose.animation.core.AnimationMismatches
import dev.keliver.compose.foundation.shape.CircleShape
import dev.keliver.compose.ui.graphics.BlendMode
import dev.keliver.compose.ui.graphics.Brush
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.ColorFilter
import dev.keliver.compose.ui.graphics.PathEffect
import dev.keliver.compose.ui.graphics.PathFillType
import dev.keliver.compose.ui.graphics.Shadow
import dev.keliver.compose.ui.graphics.ShapeReference
import dev.keliver.compose.ui.graphics.SolidColor
import dev.keliver.compose.ui.graphics.StrokeCap
import dev.keliver.compose.ui.graphics.StrokeJoin
import dev.keliver.compose.ui.graphics.TileMode
import dev.keliver.compose.ui.graphics.drawscope.DrawScope
import dev.keliver.compose.ui.graphics.drawscope.Fill
import dev.keliver.compose.ui.graphics.drawscope.Stroke
import dev.keliver.compose.ui.graphics.drawscope.clipPath
import dev.keliver.compose.ui.graphics.drawscope.clipRect
import dev.keliver.compose.ui.graphics.drawscope.inset
import dev.keliver.compose.ui.graphics.drawscope.rotate
import dev.keliver.compose.ui.graphics.drawscope.translate
import dev.keliver.compose.ui.graphics.drawscope.withTransform
import dev.keliver.compose.ui.text.TextStyle
import dev.keliver.compose.ui.text.drawText
import dev.keliver.compose.ui.text.font.FontWeight
import dev.keliver.compose.ui.text.style.TextDecoration
import dev.keliver.compose.ui.text.style.TextOverflow
import dev.keliver.compose.ui.unit.sp
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.float
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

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
    val recorder = RecordingDrawScope(CommandStack(Size(100f, 100f)))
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

  /**
   * MS4-51c: a screen written with Compose's names, with only its imports changed. The members take the classes the screen gets
   * (`Stroke`, `Fill`, `StrokeCap`, `Brush`, `BlendMode`, `ColorFilter`), and the pixels equal Compose's. `style = Fill` is Compose's default,
   * which no call carries: it is left out of the command, as when it is not passed.
   */
  @Test fun composesOwnTypes() {
    val commands = record {
      drawCircle(Color.Red, radius = 20f, center = Offset(30f, 30f), style = Stroke(4f))
      drawCircle(Color.Blue, radius = 10f, center = Offset(70f, 30f), style = Fill)
      drawLine(Color.Black, Offset(10f, 92f), Offset(90f, 92f), strokeWidth = 8f, cap = StrokeCap.Round)
      drawRect(brush = Brush.verticalGradient(listOf(Color.Red, Color.Blue)), topLeft = Offset(5f, 55f), size = Size(40f, 30f))
      drawRect(Color.Green, topLeft = Offset(55f, 55f), size = Size(30f, 30f), colorFilter = ColorFilter.tint(Color.Red, BlendMode.SrcIn), blendMode = BlendMode.Plus)
      drawRect(Color.Magenta, topLeft = Offset(5f, 5f), size = Size(20f, 20f), style = Stroke(width = 3f, miter = 2f, cap = StrokeCap.Square, join = StrokeJoin.Bevel))
    }
    assertEquals(6, commands.size)
    assertTrue("style" !in commands[1].jsonObject.getValue("a").jsonObject, "Fill is the default: it is not sent")
    val native: HostDrawScope.() -> Unit = {
      drawCircle(HostColor.Red, radius = 20f, center = HostOffset(30f, 30f), style = HostStroke(4f))
      drawCircle(HostColor.Blue, radius = 10f, center = HostOffset(70f, 30f), style = HostFill)
      drawLine(HostColor.Black, HostOffset(10f, 92f), HostOffset(90f, 92f), strokeWidth = 8f, cap = HostStrokeCap.Round)
      drawRect(brush = HostBrush.verticalGradient(listOf(HostColor.Red, HostColor.Blue)), topLeft = HostOffset(5f, 55f), size = HostSize(40f, 30f))
      drawRect(HostColor.Green, topLeft = HostOffset(55f, 55f), size = HostSize(30f, 30f), colorFilter = HostColorFilter.tint(HostColor.Red, HostBlendMode.SrcIn), blendMode = HostBlendMode.Plus)
      drawRect(HostColor.Magenta, topLeft = HostOffset(5f, 5f), size = HostSize(20f, 20f), style = HostStroke(width = 3f, miter = 2f, cap = HostStrokeCap.Square, join = HostStrokeJoin.Bevel))
    }
    assertEquals(0, differing(commands, native), "differing pixels")
  }

  /** A gradient with stops and a radial one with the default radius, from the classes the screen gets. */
  @Test fun gradientsWithStops() {
    val commands = record {
      drawRect(brush = Brush.horizontalGradient(0f to Color.Red, 0.3f to Color.Green, 1f to Color.Blue), size = Size(100f, 30f))
      drawCircle(brush = Brush.radialGradient(listOf(Color.Yellow, Color.Black)), center = Offset(50f, 70f), radius = 25f)
      drawRect(brush = SolidColor(Color.Cyan), topLeft = Offset(0f, 35f), size = Size(20f, 10f))
    }
    val native: HostDrawScope.() -> Unit = {
      drawRect(brush = HostBrush.horizontalGradient(0f to HostColor.Red, 0.3f to HostColor.Green, 1f to HostColor.Blue), size = HostSize(100f, 30f))
      drawCircle(brush = HostBrush.radialGradient(listOf(HostColor.Yellow, HostColor.Black)), center = HostOffset(50f, 70f), radius = 25f)
      drawRect(brush = HostSolidColor(HostColor.Cyan), topLeft = HostOffset(0f, 35f), size = HostSize(20f, 10f))
    }
    assertEquals(0, differing(commands, native), "differing pixels")
  }

  /** The text's style and overflow are the screen's classes: the pixels equal Compose's. */
  @Test fun textStyleAndOverflow() {
    val commands = record {
      drawText(
        "Hello Keliver World",
        topLeft = Offset(4f, 4f),
        style = TextStyle(color = Color.Blue, fontSize = 16.sp, fontWeight = FontWeight.Bold, textDecoration = TextDecoration.Underline),
        overflow = TextOverflow.Ellipsis,
        softWrap = false,
        size = Size(90f, 30f),
      )
    }
    val nativeText: HostDrawScope.(androidx.compose.ui.text.TextMeasurer) -> Unit = { m ->
      hostDrawText(
        m,
        "Hello Keliver World",
        topLeft = HostOffset(4f, 4f),
        style = HostTextStyle(color = HostColor.Blue, fontSize = 16.hostSp, fontWeight = HostFontWeight.Bold, textDecoration = HostTextDecoration.Underline),
        overflow = HostTextOverflow.Ellipsis,
        softWrap = false,
        size = HostSize(90f, 30f),
      )
    }
    assertEquals(0, differing(commands, {}, nativeText), "differing pixels")
  }

  /** A value that no call can carry is refused, loudly and at the call; it is never dropped from the drawing. */
  @Test fun aValueNoCallCanCarryIsRefused() {
    val theme = assertFailsWith<IllegalArgumentException> { RecordingGraphicsLayerScope().shape = ShapeReference.of("shapes.medium") }
    assertTrue("theme shape" in theme.message.orEmpty(), theme.message)
    val overflow = assertFailsWith<IllegalArgumentException> { record { drawText("x", overflow = TextOverflow.Visible) } }
    assertTrue("TextOverflow" in overflow.message.orEmpty(), overflow.message)
    val shadow = assertFailsWith<IllegalArgumentException> { record { drawText("x", style = TextStyle(shadow = Shadow(Color.Red))) } }
    assertTrue("shadow" in shadow.message.orEmpty(), shadow.message)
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
    val recorder = RecordingContentDrawScope(CommandStack(Size(100f, 100f)))
    recorder.drawRect(color = Color.Yellow, size = Size(100f, 50f))
    recorder.drawContent()
    recorder.drawCircle(color = Color.Red, radius = 10f, center = Offset(50f, 50f))
    val commands = Json.parseToJsonElement(recorder.recorded.toString()).jsonArray
    assertEquals(3, commands.size)
    val (differing, pixels) = contentDiffering(commands) {
      drawRect(color = HostColor.Yellow, size = HostSize(100f, 50f))
      drawContent()
      drawCircle(color = HostColor.Red, radius = 10f, center = HostOffset(50f, 50f))
    }
    assertEquals(0, differing, "differing pixels")
    // Order matters, and the content is visible: it (magenta) covers the yellow the guest drew first, so a
    // `drawContent` that did nothing leaves yellow at (50, 25).
    assertEquals(HostColor.Magenta, pixels[50 * 100 + 25])
    assertEquals(HostColor.Red, pixels[50 * 100 + 50])
  }

  /**
   * H1: `drawContent()` inside a nested block resolves to the outer scope, and must land inside the
   * block: the content is clipped to the left half, so the right half shows the box's background.
   */
  @Test fun drawContentInsideClipRect() {
    val recorder = RecordingContentDrawScope(CommandStack(Size(100f, 100f)))
    recorder.apply { clipRect(left = 0f, top = 0f, right = 50f, bottom = 100f) { drawContent() } }
    val commands = Json.parseToJsonElement(recorder.recorded.toString()).jsonArray
    assertEquals(1, commands.size)
    val (differing, pixels) = contentDiffering(commands) {
      hostClipRect(left = 0f, top = 0f, right = 50f, bottom = 100f) { this@contentDiffering.drawContent() }
    }
    assertEquals(0, differing, "differing pixels")
    assertEquals(HostColor.Magenta, pixels[25 * 100 + 50], "the content is drawn in the clip")
    assertEquals(HostColor.Blue, pixels[75 * 100 + 50], "and not outside it: the content was recorded before the clip")
  }

  /** H1: `rotate { drawContent() }` rotates the content; the box's corner is then uncovered. */
  @Test fun drawContentInsideRotate() {
    val recorder = RecordingContentDrawScope(CommandStack(Size(100f, 100f)))
    recorder.apply { rotate(degrees = 45f) { drawContent() } }
    val commands = Json.parseToJsonElement(recorder.recorded.toString()).jsonArray
    val (differing, pixels) = contentDiffering(commands) {
      hostRotate(degrees = 45f) { this@contentDiffering.drawContent() }
    }
    assertEquals(0, differing, "differing pixels")
    assertEquals(HostColor.Blue, pixels[2 * 100 + 2], "the rotated content leaves the corner uncovered")
    assertEquals(HostColor.Magenta, pixels[50 * 100 + 50])
  }

  /** The content (a magenta child) drawn by [native] through `drawWithContent`, and the guest's [commands] replayed; their pixels. */
  private fun contentDiffering(commands: JsonArray, native: androidx.compose.ui.graphics.drawscope.ContentDrawScope.() -> Unit): Pair<Int, List<HostColor>> {
    var differing = 0
    var replayedPixels = emptyList<HostColor>()
    runComposeUiTest {
      var replayed by mutableStateOf(true)
      setContent {
        CompositionLocalProvider(LocalDensity provides Density(1f)) {
          val m = Modifier.size(100.dp).testTag("box").background(HostColor.Blue)
          val content = @androidx.compose.runtime.Composable { Box(Modifier.size(100.dp).background(HostColor.Magenta)) }
          if (replayed) {
            Box(m.drawWithContent { replayContentDrawScope(commands) }) { content() }
          } else {
            Box(m.drawWithContent { native() }) { content() }
          }
        }
      }
      val guest = onNodeWithTag("box").captureToImage().toPixelMap()
      replayed = false
      val host = onNodeWithTag("box").captureToImage().toPixelMap()
      for (x in 0 until 100) for (y in 0 until 100) if (guest[x, y] != host[x, y]) differing++
      replayedPixels = (0 until 100).flatMap { x -> (0 until 100).map { y -> guest[x, y] } }
    }
    return differing to replayedPixels
  }

  /** H2: inside `inset`, `size` is the inset size, so `size.width / 2` is the half of what the block draws in. */
  @Test fun sizeInsideInset() {
    val commands = record { inset(10f) { drawRect(color = Color.Red, size = Size(size.width / 2, size.height / 2)) } }
    val native: HostDrawScope.() -> Unit = { hostInset(10f) { drawRect(color = HostColor.Red, size = HostSize(size.width / 2, size.height / 2)) } }
    assertEquals(0, differing(commands, native), "differing pixels")
    // The rectangle is 40 wide (the inset size is 80), not 50.
    val inner = commands[0].jsonObject["b"]!!.jsonObject["block"]!!.jsonArray[0].jsonObject["a"]!!.jsonObject["size"]!!.jsonArray
    assertEquals(listOf(40f, 40f), inner.map { it.jsonPrimitive.float })
  }

  /** H2: `withTransform({ inset(…) }) { … }` narrows `size` for the draw block, and only for it. */
  @Test fun sizeInsideWithTransformInset() {
    val commands = record {
      withTransform({ inset(10f) }, { drawRect(color = Color.Red, size = Size(size.width / 2, size.height / 2)) })
      drawRect(color = Color.Blue, topLeft = Offset(60f, 60f), size = Size(size.width / 4, size.height / 4))
    }
    val native: HostDrawScope.() -> Unit = {
      hostWithTransform({ hostInset(10f) }, { drawRect(color = HostColor.Red, size = HostSize(size.width / 2, size.height / 2)) })
      drawRect(color = HostColor.Blue, topLeft = HostOffset(60f, 60f), size = HostSize(size.width / 4, size.height / 4))
    }
    assertEquals(0, differing(commands, native), "differing pixels")
  }

  @Test fun sizeInsideWithTransformFourArgumentInset() {
    val commands = record {
      withTransform({ inset(10f, 20f, 30f, 40f) }, { drawRect(color = Color.Red, size = Size(size.width / 2, size.height / 2)) })
      drawRect(color = Color.Blue, topLeft = Offset(60f, 60f), size = Size(size.width / 4, size.height / 4))
    }
    val native: HostDrawScope.() -> Unit = {
      hostWithTransform({ inset(10f, 20f, 30f, 40f) }, { drawRect(color = HostColor.Red, size = HostSize(size.width / 2, size.height / 2)) })
      drawRect(color = HostColor.Blue, topLeft = HostOffset(60f, 60f), size = HostSize(size.width / 4, size.height / 4))
    }
    assertEquals(0, differing(commands, native), "differing pixels")
  }

  /** A screen's `RoundRect` is Compose's own, as its `CornerRadius` is: whatever made it, the host has an equal one. */
  @Test fun aRoundRectIsComposesOwn() {
    val rect = Rect(1f, 2f, 30f, 40f)
    val a = CornerRadius(8f)
    val b = CornerRadius(0.1f, 6.5f)
    val c = CornerRadius(3f, 0f)
    val sent = listOf(
      RoundRect(rect, a),
      RoundRect(1f, 2f, 30f, 40f, b),
      RoundRect(1f, 2f, 30f, 40f, 4f, 5f),
      RoundRect(rect, a, b, c),
      RoundRect(rect, topRight = a),
      RoundRect(1f, 2f, 30f, 40f, a, c, b, a),
      RoundRect(1f, 2f, 30f, 40f, bottomLeftCornerRadius = b),
      RoundRect(1f, 2f, 30f, 40f),
      RoundRect.Zero,
    )
    val path = Path().apply { sent.forEach { addRoundRect(it) } }
    val received = Json.parseToJsonElement(path.recorded.toString()).jsonArray.map {
      GeneratedReplay.replay(it.jsonObject.getValue("a").jsonObject.getValue("roundRect"))
    }
    assertEquals<List<Any>>(sent, received)
  }

  /** H3: a `Path` reused across re-recordings (`remember { Path() }` + `reset()`) does not grow, and keeps its fill type. */
  @Test fun aReusedPathDoesNotGrow() {
    val path = Path()
    path.fillType = PathFillType.EvenOdd
    fun frame() = record {
      path.reset()
      path.addRect(Rect(10f, 10f, 60f, 60f))
      path.addRect(Rect(30f, 30f, 80f, 80f))
      drawPath(path, color = Color.Red)
    }
    val first = frame()
    repeat(20) { frame() }
    val later = frame()
    assertEquals(first.toString(), later.toString(), "bytes per frame do not grow")
    assertEquals(4, path.recorded.size, "fillType, reset and the two rects")
    val native: HostDrawScope.() -> Unit = {
      val p = HostPath()
      p.fillType = HostPathFillType.EvenOdd
      p.reset()
      p.addRect(HostRect(10f, 10f, 60f, 60f))
      p.addRect(HostRect(30f, 30f, 80f, 80f))
      drawPath(p, color = HostColor.Red)
    }
    assertEquals(0, differing(later, native), "differing pixels")
  }

  /** M1: a command tag a host does not know is skipped (top level and inside a block) and reported once, never thrown. */
  @Test fun anUnknownTagIsSkippedAndReported() {
    val unknown = buildJsonObject { put("c", JsonPrimitive(99999)) }
    val known = record { translate(left = 10f, top = 10f) { drawRect(color = Color.Red, size = Size(40f, 40f)) } }[0].jsonObject
    val inner = known["b"]!!.jsonObject["block"]!!.jsonArray
    val patched = buildJsonObject {
      known.forEach { (k, v) -> if (k != "b") put(k, v) }
      put("b", buildJsonObject { put("block", JsonArray(listOf(unknown) + inner + unknown)) })
    }
    val commands = JsonArray(listOf(unknown, patched, unknown))
    val reported = mutableListOf<String>()
    ScopeReplayMismatches.reset()
    ScopeReplayMismatches.sink = { reported += it }
    try {
      val native: HostDrawScope.() -> Unit = { hostTranslate(left = 10f, top = 10f) { drawRect(color = HostColor.Red, size = HostSize(40f, 40f)) } }
      assertEquals(0, differing(commands, native), "the known commands still draw")
    } finally {
      ScopeReplayMismatches.sink = { println("keliver-compose: $it") }
    }
    assertEquals(1, reported.size, "reported once per scope and tag: $reported")
    assertTrue("99999" in reported.single())
    assertEquals(setOf("DrawScope:99999"), ScopeReplayMismatches.skipped)
  }

  /**
   * Review of #576, blocking 3 (host side): a command the host cannot decode (a theme reference where the draw phase wants a literal
   * colour, a wrong shape of arguments, a missing argument) is never thrown in the draw pass. It is left out and reported once (per scope,
   * tag and kind of error), at the top level and inside a nested block, and the rest is drawn.
   */
  @Test fun aCommandTheHostCannotDecodeIsLeftOutAndReportedNeverThrown() {
    val two = record {
      drawRect(color = Color.Red, size = Size(40f, 40f))
      drawRect(color = Color.Blue, topLeft = Offset(50f, 0f), size = Size(40f, 40f))
    }
    val bad = two[0].jsonObject
    val reference = buildJsonObject {
      bad.forEach { (k, v) ->
        if (k != "a") {
          put(k, v)
        } else {
          put("a", buildJsonObject { v.jsonObject.forEach { (n, x) -> put(n, if (n == "color") buildJsonObject { put("ref", JsonPrimitive("colorScheme.primary")) } else x) } })
        }
      }
    }
    val wrongShape = buildJsonObject { bad.forEach { (k, v) -> put(k, if (k == "a") JsonPrimitive("not an object") else v) } }
    val missing = buildJsonObject { bad.forEach { (k, v) -> put(k, if (k == "a") buildJsonObject { } else v) } }
    val good = two[1]
    val nested = record { translate(left = 0f, top = 60f) { drawRect(color = Color.Green, size = Size(20f, 20f)) } }[0].jsonObject
    val nestedWithBad = buildJsonObject {
      nested.forEach { (k, v) -> if (k != "b") put(k, v) }
      put("b", buildJsonObject { put("block", JsonArray(listOf(reference) + nested["b"]!!.jsonObject["block"]!!.jsonArray + wrongShape)) })
    }
    val commands = JsonArray(listOf(reference, wrongShape, missing, good, reference, nestedWithBad))
    val reported = mutableListOf<String>()
    ScopeReplayMismatches.reset()
    ScopeReplayMismatches.sink = { reported += it }
    try {
      val native: HostDrawScope.() -> Unit = {
        drawRect(color = HostColor.Blue, topLeft = HostOffset(50f, 0f), size = HostSize(40f, 40f))
        hostTranslate(left = 0f, top = 60f) { drawRect(color = HostColor.Green, size = HostSize(20f, 20f)) }
      }
      assertEquals(0, differing(commands, native), "the commands that decode are drawn, the others left out")
    } finally {
      ScopeReplayMismatches.sink = { println("keliver-compose: $it") }
    }
    // One report per tag and kind of exception: an IllegalArgumentException (the reference, the wrong shape) and a NoSuchElementException (the missing argument).
    assertEquals(2, reported.size, "reported once each: $reported")
    assertTrue(reported.all { "could not be decoded" in it && "left out" in it }, reported.toString())
  }

  /** `graphicsLayer {}`: recorded setters replayed on the host's `GraphicsLayerScope`; a layer-phase read is an error stub. */
  @Test fun graphicsLayer() {
    val recorder = RecordingGraphicsLayerScope(CommandStack(Size(100f, 100f)))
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

  /** MS4-51c: `graphicsLayer { shape = CircleShape; clip = true; ... }` with Compose's names, the pixels equal Compose's. */
  @Test fun graphicsLayerShapeBlendAndFilter() {
    val recorder = RecordingGraphicsLayerScope(CommandStack(Size(100f, 100f)))
    recorder.shape = CircleShape
    recorder.clip = true
    recorder.colorFilter = ColorFilter.tint(Color.Blue, BlendMode.SrcAtop)
    recorder.blendMode = BlendMode.Plus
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
                shape = HostCircleShape
                clip = true
                colorFilter = HostColorFilter.tint(HostColor.Blue, HostBlendMode.SrcAtop)
                blendMode = HostBlendMode.Plus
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
    // The circle clips the corners: the layer is not one colour, so the comparison is not of two blank images.
    assertTrue(maps[1].toSet().size > 1)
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

  /** Review B1: a screen's `CornerRadius(8f)` is Compose's own class; all four forms of `drawRoundRect` take it, the pixels equal Compose's. */
  @Test fun drawRoundRectTakesComposesCornerRadius() {
    val commands = record {
      drawRoundRect(Color.Red, topLeft = Offset(5f, 5f), size = Size(40f, 30f), cornerRadius = CornerRadius(12f))
      drawRoundRect(Color.Blue, topLeft = Offset(55f, 5f), size = Size(40f, 30f), cornerRadius = CornerRadius(20f, 6f), style = Stroke(3f))
      drawRoundRect(Brush.verticalGradient(listOf(Color.Green, Color.Yellow)), topLeft = Offset(5f, 50f), size = Size(40f, 40f), cornerRadius = CornerRadius(8f))
      drawRoundRect(Brush.horizontalGradient(listOf(Color.Cyan, Color.Magenta)), topLeft = Offset(55f, 50f), size = Size(40f, 40f), cornerRadius = CornerRadius(4f, 16f), style = Stroke(2f))
    }
    assertEquals(4, commands.size)
    val native: HostDrawScope.() -> Unit = {
      drawRoundRect(HostColor.Red, topLeft = HostOffset(5f, 5f), size = HostSize(40f, 30f), cornerRadius = CornerRadius(12f))
      drawRoundRect(HostColor.Blue, topLeft = HostOffset(55f, 5f), size = HostSize(40f, 30f), cornerRadius = CornerRadius(20f, 6f), style = HostStroke(3f))
      drawRoundRect(HostBrush.verticalGradient(listOf(HostColor.Green, HostColor.Yellow)), topLeft = HostOffset(5f, 50f), size = HostSize(40f, 40f), cornerRadius = CornerRadius(8f))
      drawRoundRect(HostBrush.horizontalGradient(listOf(HostColor.Cyan, HostColor.Magenta)), topLeft = HostOffset(55f, 50f), size = HostSize(40f, 40f), cornerRadius = CornerRadius(4f, 16f), style = HostStroke(2f))
    }
    assertEquals(0, differing(commands, native), "differing pixels")
  }

  /** Review B2: one `PathEffect` class with Compose's API; `Stroke(pathEffect = …)` and the draw members' `pathEffect` take it (corner and chain cross). */
  @Test fun pathEffectsOfComposesApi() {
    val commands = record {
      drawRect(Color.Red, topLeft = Offset(8f, 8f), size = Size(40f, 40f), style = Stroke(width = 3f, pathEffect = PathEffect.cornerPathEffect(12f)))
      drawLine(Color.Blue, Offset(10f, 70f), Offset(60f, 90f), strokeWidth = 4f, pathEffect = PathEffect.chainPathEffect(PathEffect.cornerPathEffect(6f), PathEffect.cornerPathEffect(3f)))
      drawPath(
        Path().also {
          it.moveTo(60f, 10f)
          it.lineTo(90f, 20f)
          it.lineTo(60f, 40f)
        },
        Color.Black,
        style = Stroke(width = 3f, pathEffect = PathEffect.cornerPathEffect(10f)),
      )
    }
    val native: HostDrawScope.() -> Unit = {
      drawRect(HostColor.Red, topLeft = HostOffset(8f, 8f), size = HostSize(40f, 40f), style = HostStroke(width = 3f, pathEffect = HostPathEffect.cornerPathEffect(12f)))
      drawLine(HostColor.Blue, HostOffset(10f, 70f), HostOffset(60f, 90f), strokeWidth = 4f, pathEffect = HostPathEffect.chainPathEffect(HostPathEffect.cornerPathEffect(6f), HostPathEffect.cornerPathEffect(3f)))
      drawPath(
        HostPath().also {
          it.moveTo(60f, 10f)
          it.lineTo(90f, 20f)
          it.lineTo(60f, 40f)
        },
        HostColor.Black,
        style = HostStroke(width = 3f, pathEffect = HostPathEffect.cornerPathEffect(10f)),
      )
    }
    assertEquals(0, differing(commands, native), "differing pixels")
  }

  /** Design §46b: a dash crosses as call 960 (intervals and phase), on a `Stroke` and on a draw member's `pathEffect`, and draws as in Compose. */
  @Test fun aDashPathEffectDrawsAsInCompose() {
    val commands = record {
      drawRect(Color.Red, topLeft = Offset(8f, 8f), size = Size(40f, 40f), style = Stroke(width = 3f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 5f))))
      drawLine(Color.Blue, Offset(10f, 70f), Offset(90f, 90f), strokeWidth = 4f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 3f, 2f, 3f), 4f))
      drawCircle(Color.Black, radius = 20f, center = Offset(70f, 30f), style = Stroke(width = 2f, pathEffect = PathEffect.chainPathEffect(PathEffect.dashPathEffect(floatArrayOf(8f, 4f)), PathEffect.cornerPathEffect(3f))))
    }
    val native: HostDrawScope.() -> Unit = {
      drawRect(HostColor.Red, topLeft = HostOffset(8f, 8f), size = HostSize(40f, 40f), style = HostStroke(width = 3f, pathEffect = HostPathEffect.dashPathEffect(floatArrayOf(10f, 5f))))
      drawLine(HostColor.Blue, HostOffset(10f, 70f), HostOffset(90f, 90f), strokeWidth = 4f, pathEffect = HostPathEffect.dashPathEffect(floatArrayOf(6f, 3f, 2f, 3f), 4f))
      drawCircle(HostColor.Black, radius = 20f, center = HostOffset(70f, 30f), style = HostStroke(width = 2f, pathEffect = HostPathEffect.chainPathEffect(HostPathEffect.dashPathEffect(floatArrayOf(8f, 4f)), HostPathEffect.cornerPathEffect(3f))))
    }
    assertEquals(0, differing(commands, native), "differing pixels")
    // The dashes are really there: a solid stroke differs from the dashed one.
    val solid: HostDrawScope.() -> Unit = {
      drawRect(HostColor.Red, topLeft = HostOffset(8f, 8f), size = HostSize(40f, 40f), style = HostStroke(width = 3f))
      drawLine(HostColor.Blue, HostOffset(10f, 70f), HostOffset(90f, 90f), strokeWidth = 4f)
      drawCircle(HostColor.Black, radius = 20f, center = HostOffset(70f, 30f), style = HostStroke(width = 2f))
    }
    assertTrue(differing(commands, solid) > 0, "a dashed stroke must differ from a solid one")
  }

  @Test fun stampedDoesNotCompileAndTheIntervalsRuleHolds() {
    assertEquals(PathEffect.dashPathEffect(floatArrayOf(2f, 3f), 1f), PathEffect.dashPathEffect(floatArrayOf(2f, 3f), 1f))
    assertFailsWith<IllegalArgumentException> { PathEffect.dashPathEffect(floatArrayOf(1f)) } // Compose's rule: an even count, at least two
  }

  /**
   * Review A: an exception that a CONVERSION throws in a draw block. A debug recording throws it where the value was passed; a release
   * recording reports it once and leaves out that command only; the rest of the block is recorded. An exception of the app's own is not
   * touched either way. The sink is injected, and no time is read.
   */
  @Test fun aFailedConversionIsThrownInDebugAndLeftOutInRelease() {
    val reports = mutableListOf<String>()
    val savedSink = AnimationMismatches.sink
    AnimationMismatches.sink = { reports += it }
    AnimationMismatches.reset()
    try {
      fun scope(debug: Boolean) = RecordingDrawScope(CommandStack(Size(100f, 100f)).leaveOutFailedCommands(debug))
      assertFailsWith<IllegalArgumentException> { scope(debug = true).drawText("x", overflow = TextOverflow.Visible) }
      assertTrue(reports.isEmpty(), "a debug recording throws, it does not report")

      val release = scope(debug = false)
      release.drawRect(Color.Red, size = Size(10f, 10f))
      release.drawText("x", overflow = TextOverflow.Visible)
      release.drawText("y", overflow = TextOverflow.Visible)
      release.drawRect(Color.Blue, size = Size(10f, 10f))
      assertEquals(2, release.recorded.size, "only the failed commands are left out")
      assertEquals(1, reports.size, "the same failure is reported once")
      assertTrue("IllegalArgumentException" in reports.single() && "TextOverflow" !in reports.single(), reports.single())

      // A failure inside a nested block leaves out its command; the block's other commands and the block stay.
      val nested = scope(debug = false)
      nested.translate(left = 1f) {
        drawRect(Color.Red, size = Size(5f, 5f))
        drawText("z", style = TextStyle(shadow = Shadow(Color.Red)))
        drawRect(Color.Green, size = Size(5f, 5f))
      }
      val inner = nested.recorded.single().jsonObject.getValue("b").jsonObject.getValue("block").jsonArray
      assertEquals(2, inner.size)

      // The app's own exception is not a conversion: it passes in both builds.
      for (debug in listOf(true, false)) {
        assertFailsWith<IllegalStateException> { scope(debug).run { check(false) { "the app's own" } } }
      }
    } finally {
      AnimationMismatches.sink = savedSink
      AnimationMismatches.reset()
    }
  }

  /** Review optional: the JSON of a cap, join and blend mode is made once, and the last brush and stroke are kept by identity. */
  @Test fun theSameValueIsConvertedOnce() {
    val recorder = RecordingDrawScope(CommandStack(Size(100f, 100f)))
    val brush = Brush.verticalGradient(listOf(Color.Red, Color.Blue))
    val stroke = Stroke(width = 3f, cap = StrokeCap.Round, join = StrokeJoin.Bevel)
    recorder.drawRect(brush, size = Size(10f, 10f), style = stroke, blendMode = BlendMode.Plus)
    recorder.drawRect(brush, size = Size(20f, 20f), style = stroke, blendMode = BlendMode.Plus)
    val (a, b) = recorder.recorded.map { it.jsonObject.getValue("a").jsonObject }
    assertTrue(a.getValue("brush") === b.getValue("brush"), "the same Brush object was converted twice")
    assertTrue(a.getValue("style") === b.getValue("style"), "the same Stroke object was converted twice")
    assertTrue(a.getValue("blendMode") === b.getValue("blendMode"), "a blend mode's JSON is made once")
    // A Stroke that is equal but another object converts to an equal result (the cache is by identity, never by a stale value).
    recorder.drawRect(Brush.verticalGradient(listOf(Color.Green, Color.Yellow)), size = Size(5f, 5f), style = Stroke(width = 9f))
    val c = recorder.recorded.last().jsonObject.getValue("a").jsonObject
    assertTrue(c.getValue("brush") != a.getValue("brush"), "another brush must not take the last one's JSON")
    assertTrue(c.getValue("style") != a.getValue("style"), "another stroke must not take the last one's JSON")
  }
}
