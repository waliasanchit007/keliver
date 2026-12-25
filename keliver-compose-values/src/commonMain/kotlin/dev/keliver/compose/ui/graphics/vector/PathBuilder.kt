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

/**
 * The guest mirror of `androidx.compose.ui.graphics.vector.PathBuilder`: the receiver of a vector's `path { }`, a command per
 * method, with Compose's names, parameters and order.
 */
public class PathBuilder {
  private val added = ArrayList<PathNode>()

  public val nodes: List<PathNode>
    get() = added

  private fun add(node: PathNode): PathBuilder {
    added.add(node)
    return this
  }

  /** Closes the current contour. */
  public fun close(): PathBuilder = add(PathNode.Close)

  public fun moveTo(x: Float, y: Float): PathBuilder = add(PathNode.MoveTo(x, y))

  public fun moveToRelative(dx: Float, dy: Float): PathBuilder = add(PathNode.RelativeMoveTo(dx, dy))

  public fun lineTo(x: Float, y: Float): PathBuilder = add(PathNode.LineTo(x, y))

  public fun lineToRelative(dx: Float, dy: Float): PathBuilder = add(PathNode.RelativeLineTo(dx, dy))

  public fun horizontalLineTo(x: Float): PathBuilder = add(PathNode.HorizontalTo(x))

  public fun horizontalLineToRelative(dx: Float): PathBuilder = add(PathNode.RelativeHorizontalTo(dx))

  public fun verticalLineTo(y: Float): PathBuilder = add(PathNode.VerticalTo(y))

  public fun verticalLineToRelative(dy: Float): PathBuilder = add(PathNode.RelativeVerticalTo(dy))

  public fun curveTo(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float): PathBuilder =
    add(PathNode.CurveTo(x1, y1, x2, y2, x3, y3))

  public fun curveToRelative(dx1: Float, dy1: Float, dx2: Float, dy2: Float, dx3: Float, dy3: Float): PathBuilder =
    add(PathNode.RelativeCurveTo(dx1, dy1, dx2, dy2, dx3, dy3))

  public fun reflectiveCurveTo(x1: Float, y1: Float, x2: Float, y2: Float): PathBuilder =
    add(PathNode.ReflectiveCurveTo(x1, y1, x2, y2))

  public fun reflectiveCurveToRelative(dx1: Float, dy1: Float, dx2: Float, dy2: Float): PathBuilder =
    add(PathNode.RelativeReflectiveCurveTo(dx1, dy1, dx2, dy2))

  public fun quadTo(x1: Float, y1: Float, x2: Float, y2: Float): PathBuilder = add(PathNode.QuadTo(x1, y1, x2, y2))

  public fun quadToRelative(dx1: Float, dy1: Float, dx2: Float, dy2: Float): PathBuilder =
    add(PathNode.RelativeQuadTo(dx1, dy1, dx2, dy2))

  public fun reflectiveQuadTo(x1: Float, y1: Float): PathBuilder = add(PathNode.ReflectiveQuadTo(x1, y1))

  public fun reflectiveQuadToRelative(dx1: Float, dy1: Float): PathBuilder = add(PathNode.RelativeReflectiveQuadTo(dx1, dy1))

  public fun arcTo(
    horizontalEllipseRadius: Float,
    verticalEllipseRadius: Float,
    theta: Float,
    isMoreThanHalf: Boolean,
    isPositiveArc: Boolean,
    x1: Float,
    y1: Float,
  ): PathBuilder = add(PathNode.ArcTo(horizontalEllipseRadius, verticalEllipseRadius, theta, isMoreThanHalf, isPositiveArc, x1, y1))

  public fun arcToRelative(
    a: Float,
    b: Float,
    theta: Float,
    isMoreThanHalf: Boolean,
    isPositiveArc: Boolean,
    dx1: Float,
    dy1: Float,
  ): PathBuilder = add(PathNode.RelativeArcTo(a, b, theta, isMoreThanHalf, isPositiveArc, dx1, dy1))
}
