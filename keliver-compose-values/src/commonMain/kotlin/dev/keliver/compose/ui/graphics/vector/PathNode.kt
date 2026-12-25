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
package dev.keliver.compose.ui.graphics.vector

import androidx.compose.runtime.Immutable

/**
 * The guest mirror of `androidx.compose.ui.graphics.vector.PathNode`: one command of a vector's path, as in SVG. The names and
 * the order of the parts are Compose's.
 */
@Immutable
public sealed class PathNode(public val isCurve: Boolean = false, public val isQuad: Boolean = false) {
  @Immutable
  public object Close : PathNode()

  @Immutable
  public data class RelativeMoveTo(val dx: Float, val dy: Float) : PathNode()

  @Immutable
  public data class MoveTo(val x: Float, val y: Float) : PathNode()

  @Immutable
  public data class RelativeLineTo(val dx: Float, val dy: Float) : PathNode()

  @Immutable
  public data class LineTo(val x: Float, val y: Float) : PathNode()

  @Immutable
  public data class RelativeHorizontalTo(val dx: Float) : PathNode()

  @Immutable
  public data class HorizontalTo(val x: Float) : PathNode()

  @Immutable
  public data class RelativeVerticalTo(val dy: Float) : PathNode()

  @Immutable
  public data class VerticalTo(val y: Float) : PathNode()

  @Immutable
  public data class RelativeCurveTo(
    val dx1: Float,
    val dy1: Float,
    val dx2: Float,
    val dy2: Float,
    val dx3: Float,
    val dy3: Float,
  ) : PathNode(isCurve = true)

  @Immutable
  public data class CurveTo(
    val x1: Float,
    val y1: Float,
    val x2: Float,
    val y2: Float,
    val x3: Float,
    val y3: Float,
  ) : PathNode(isCurve = true)

  @Immutable
  public data class RelativeReflectiveCurveTo(
    val dx1: Float,
    val dy1: Float,
    val dx2: Float,
    val dy2: Float,
  ) : PathNode(isCurve = true)

  @Immutable
  public data class ReflectiveCurveTo(
    val x1: Float,
    val y1: Float,
    val x2: Float,
    val y2: Float,
  ) : PathNode(isCurve = true)

  @Immutable
  public data class RelativeQuadTo(
    val dx1: Float,
    val dy1: Float,
    val dx2: Float,
    val dy2: Float,
  ) : PathNode(isQuad = true)

  @Immutable
  public data class QuadTo(
    val x1: Float,
    val y1: Float,
    val x2: Float,
    val y2: Float,
  ) : PathNode(isQuad = true)

  @Immutable
  public data class RelativeReflectiveQuadTo(val dx: Float, val dy: Float) : PathNode(isQuad = true)

  @Immutable
  public data class ReflectiveQuadTo(val x: Float, val y: Float) : PathNode(isQuad = true)

  @Immutable
  public data class RelativeArcTo(
    val horizontalEllipseRadius: Float,
    val verticalEllipseRadius: Float,
    val theta: Float,
    val isMoreThanHalf: Boolean,
    val isPositiveArc: Boolean,
    val arcStartDx: Float,
    val arcStartDy: Float,
  ) : PathNode()

  @Immutable
  public data class ArcTo(
    val horizontalEllipseRadius: Float,
    val verticalEllipseRadius: Float,
    val theta: Float,
    val isMoreThanHalf: Boolean,
    val isPositiveArc: Boolean,
    val arcStartX: Float,
    val arcStartY: Float,
  ) : PathNode()
}
