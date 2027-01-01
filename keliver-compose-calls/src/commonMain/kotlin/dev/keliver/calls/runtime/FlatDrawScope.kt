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
@file:OptIn(InternalCallApi::class, KeliverGeneratedApi::class)

package dev.keliver.calls.runtime

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import dev.keliver.calls.compose.ui.graphics.drawscope.ContentDrawScope
import dev.keliver.calls.compose.ui.graphics.drawscope.DrawScope
import dev.keliver.calls.compose.ui.graphics.drawscope.RecordingContentDrawScope
import dev.keliver.calls.compose.ui.graphics.drawscope.RecordingDrawScope
import dev.keliver.compose.perframe.FlatRecording
import dev.keliver.compose.ui.graphics.BlendMode
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.ColorFilter
import dev.keliver.compose.ui.graphics.PathEffect
import dev.keliver.compose.ui.graphics.StrokeCap
import dev.keliver.compose.ui.graphics.drawscope.DrawStyle
import dev.keliver.compose.ui.graphics.drawscope.Stroke
import dev.keliver.compose.wire.KeliverGeneratedApi

/** Runs [block] as a trial run of a drawing (docs/MOVING_DRAWINGS.md), written into [into]. */
@InternalCallApi
public fun recordFlat(stack: CommandStack, into: FlatRecording, block: DrawScope.() -> Unit) {
  FlatDrawScope(stack, into, RecordingDrawScope(stack)).apply(block).finish()
}

/** [recordFlat] for a `drawWithContent` block. */
@InternalCallApi
public fun recordFlatContent(stack: CommandStack, into: FlatRecording, block: ContentDrawScope.() -> Unit) {
  val json = RecordingContentDrawScope(stack)
  val flat = FlatDrawScope(stack, into, json)
  FlatContentDrawScope(json, flat).block()
  flat.finish()
}

private class FlatContentDrawScope(private val json: ContentDrawScope, flat: DrawScope) :
  ContentDrawScope,
  DrawScope by flat {
  override fun drawContent() = json.drawContent()
}

/**
 * A [DrawScope] that writes down the calls with a colour as numbers, in the order of [json]'s JSON, and leaves every other call, and
 * every argument that is not a plain number, to [json]. What [json] recorded before a call is taken over first, so the order holds.
 */
private class FlatDrawScope(override val stack: CommandStack, private val into: FlatRecording, private val json: DrawScope) : DrawScope by json {
  fun finish() {
    if (stack.waiting > 0) into.json(stack.take())
  }

  /** Whether a call can be written as numbers here: not inside a block, and with nothing that needs JSON. */
  private fun plain(c: Color, a: Offset?, b: Offset?, size: Size?, x: Float?, y: Float?, colorFilter: ColorFilter?, blendMode: BlendMode?): Boolean =
    colorFilter == null && blendMode == null && !stack.nested && !c.isReference && c != Color.Unspecified && real(a) && real(b) &&
      (size == null || (size.width * 0f == 0f && size.height * 0f == 0f)) && real(x) && real(y)

  private fun real(x: Float?) = x == null || x * 0f == 0f
  private fun real(o: Offset?) = o == null || (o.x * 0f == 0f && o.y * 0f == 0f)
  private fun plain(s: DrawStyle?) = s !is Stroke || (s.pathEffect == null && real(s.width) && real(s.miter))

  /** The call [tag] with the optional arguments [given] (a bit each), and its colour, which is the first. */
  private fun begin(tag: Int, given: Int, c: Color) {
    finish()
    into.shape(tag * 1024 + given)
    into.number(c.argb.toDouble())
  }

  private fun put(x: Float?) {
    if (x != null) into.number(x.toDouble())
  }

  private fun put(o: Offset?) {
    if (o == null) return
    into.number(o.x.toDouble())
    into.number(o.y.toDouble())
  }

  private fun put(s: Size?) {
    if (s == null) return
    into.number(s.width.toDouble())
    into.number(s.height.toDouble())
  }

  private fun put(s: DrawStyle?) {
    if (s !is Stroke) return
    into.shape(s.cap.value * 8 + s.join.value)
    into.number(s.width.toDouble())
    into.number(s.miter.toDouble())
  }

  private fun bit(n: Int, x: Any?) = if (x != null) 1 shl n else 0

  override fun drawLine(color: Color, start: Offset, end: Offset, strokeWidth: Float?, cap: StrokeCap?, pathEffect: PathEffect?, alpha: Float?, colorFilter: ColorFilter?, blendMode: BlendMode?) {
    val c = resolved(color)
    if (pathEffect != null || !plain(c, start, end, null, strokeWidth, alpha, colorFilter, blendMode)) {
      return json.drawLine(color, start, end, strokeWidth, cap, pathEffect, alpha, colorFilter, blendMode)
    }
    begin(820, bit(0, strokeWidth) + bit(1, alpha) + (if (cap == null) 0 else (cap.value + 1) * 4), c)
    put(start)
    put(end)
    put(strokeWidth)
    put(alpha)
  }

  override fun drawRect(color: Color, topLeft: Offset?, size: Size?, alpha: Float?, style: DrawStyle?, colorFilter: ColorFilter?, blendMode: BlendMode?) {
    if (!box(822, color, topLeft, size, alpha, style, colorFilter, blendMode)) json.drawRect(color, topLeft, size, alpha, style, colorFilter, blendMode)
  }

  override fun drawOval(color: Color, topLeft: Offset?, size: Size?, alpha: Float?, style: DrawStyle?, colorFilter: ColorFilter?, blendMode: BlendMode?) {
    if (!box(828, color, topLeft, size, alpha, style, colorFilter, blendMode)) json.drawOval(color, topLeft, size, alpha, style, colorFilter, blendMode)
  }

  private fun box(tag: Int, color: Color, topLeft: Offset?, size: Size?, alpha: Float?, style: DrawStyle?, colorFilter: ColorFilter?, blendMode: BlendMode?): Boolean {
    val c = resolved(color)
    if (!plain(style) || !plain(c, topLeft, null, size, alpha, null, colorFilter, blendMode)) return false
    begin(tag, bit(0, topLeft) + bit(1, size) + bit(2, alpha) + bit(3, style as? Stroke), c)
    put(topLeft)
    put(size)
    put(alpha)
    put(style)
    return true
  }

  override fun drawRoundRect(color: Color, topLeft: Offset?, size: Size?, cornerRadius: CornerRadius?, style: DrawStyle?, alpha: Float?, colorFilter: ColorFilter?, blendMode: BlendMode?) {
    val c = resolved(color)
    if (!plain(style) || !plain(c, topLeft, null, size, alpha, null, colorFilter, blendMode) || !(real(cornerRadius?.x) && real(cornerRadius?.y))) {
      return json.drawRoundRect(color, topLeft, size, cornerRadius, style, alpha, colorFilter, blendMode)
    }
    begin(824, bit(0, topLeft) + bit(1, size) + bit(2, alpha) + bit(3, style as? Stroke) + bit(4, cornerRadius), c)
    put(topLeft)
    put(size)
    put(cornerRadius?.x)
    put(cornerRadius?.y)
    put(style)
    put(alpha)
  }

  override fun drawCircle(color: Color, radius: Float?, center: Offset?, alpha: Float?, style: DrawStyle?, colorFilter: ColorFilter?, blendMode: BlendMode?) {
    val c = resolved(color)
    if (!plain(style) || !plain(c, center, null, null, radius, alpha, colorFilter, blendMode)) {
      return json.drawCircle(color, radius, center, alpha, style, colorFilter, blendMode)
    }
    begin(826, bit(0, radius) + bit(1, center) + bit(2, alpha) + bit(3, style as? Stroke), c)
    put(radius)
    put(center)
    put(alpha)
    put(style)
  }

  override fun drawArc(color: Color, startAngle: Float, sweepAngle: Float, useCenter: Boolean, topLeft: Offset?, size: Size?, alpha: Float?, style: DrawStyle?, colorFilter: ColorFilter?, blendMode: BlendMode?) {
    val c = resolved(color)
    if (!plain(style) || !plain(c, topLeft, null, size, startAngle, sweepAngle, colorFilter, blendMode) || !real(alpha)) {
      return json.drawArc(color, startAngle, sweepAngle, useCenter, topLeft, size, alpha, style, colorFilter, blendMode)
    }
    begin(830, bit(0, topLeft) + bit(1, size) + bit(2, alpha) + bit(3, style as? Stroke) + (if (useCenter) 16 else 0), c)
    put(startAngle)
    put(sweepAngle)
    put(topLeft)
    put(size)
    put(alpha)
    put(style)
  }
}
