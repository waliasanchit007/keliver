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

import kotlin.math.abs
import kotlin.math.floor

/**
 * A path that came over the wire: its SVG text, parsed when somebody reads a node. A host hands [text] to Compose's own parser
 * once per icon, so a list row that decodes an icon parses no path.
 */
internal class PathText(val text: String) : AbstractList<PathNode>() {
  private val parsed by lazy(LazyThreadSafetyMode.NONE) { PathParser().pathStringToNodes(text) }
  override val size: Int get() = parsed.size
  override fun get(index: Int): PathNode = parsed[index]
}

/** This path as SVG text that Compose's `addPathNodes` reads back to the same nodes, as short as it can be without rounding. */
internal fun List<PathNode>.pathText(): String {
  if (this is PathText) return text
  val out = PathTextWriter()
  for (node in this) out.add(node)
  return out.toString()
}

private class PathTextWriter {
  private val out = StringBuilder()
  private var last = ' '
  private var afterNumber = false

  fun add(node: PathNode) {
    when (node) {
      PathNode.Close -> put('z')
      is PathNode.MoveTo -> put('M', node.x, node.y)
      is PathNode.RelativeMoveTo -> put('m', node.dx, node.dy)
      is PathNode.LineTo -> put('L', node.x, node.y)
      is PathNode.RelativeLineTo -> put('l', node.dx, node.dy)
      is PathNode.HorizontalTo -> put('H', node.x)
      is PathNode.RelativeHorizontalTo -> put('h', node.dx)
      is PathNode.VerticalTo -> put('V', node.y)
      is PathNode.RelativeVerticalTo -> put('v', node.dy)
      is PathNode.CurveTo -> put('C', node.x1, node.y1, node.x2, node.y2, node.x3, node.y3)
      is PathNode.RelativeCurveTo -> put('c', node.dx1, node.dy1, node.dx2, node.dy2, node.dx3, node.dy3)
      is PathNode.ReflectiveCurveTo -> put('S', node.x1, node.y1, node.x2, node.y2)
      is PathNode.RelativeReflectiveCurveTo -> put('s', node.dx1, node.dy1, node.dx2, node.dy2)
      is PathNode.QuadTo -> put('Q', node.x1, node.y1, node.x2, node.y2)
      is PathNode.RelativeQuadTo -> put('q', node.dx1, node.dy1, node.dx2, node.dy2)
      is PathNode.ReflectiveQuadTo -> put('T', node.x, node.y)
      is PathNode.RelativeReflectiveQuadTo -> put('t', node.dx, node.dy)
      is PathNode.ArcTo -> put(
        'A',
        node.horizontalEllipseRadius,
        node.verticalEllipseRadius,
        node.theta,
        flag(node.isMoreThanHalf),
        flag(node.isPositiveArc),
        node.arcStartX,
        node.arcStartY,
      )
      is PathNode.RelativeArcTo -> put(
        'a',
        node.horizontalEllipseRadius,
        node.verticalEllipseRadius,
        node.theta,
        flag(node.isMoreThanHalf),
        flag(node.isPositiveArc),
        node.arcStartDx,
        node.arcStartDy,
      )
    }
  }

  private fun flag(on: Boolean): Float = if (on) 1f else 0f

  private fun put(command: Char, vararg numbers: Float) {
    // A repeated command's letter can be left out, except where the parsers read the numbers otherwise: after a move they are
    // lines, a close has none, and Compose reads an arc's one-character flags in the first arc of a letter only.
    if (command != last || command in "MmzAa") {
      out.append(command)
      afterNumber = false
    }
    last = command
    for (n in numbers) {
      val text = n.shortText()
      if (afterNumber && text[0] != '-') out.append(' ')
      out.append(text)
      afterNumber = true
    }
  }

  override fun toString(): String = out.toString()
}

private val decimals = doubleArrayOf(1.0, 1e1, 1e2, 1e3, 1e4, 1e5, 1e6, 1e7, 1e8, 1e9)

/**
 * The fewest decimals that read back as this very float: `.5`, `-3`, `16.17` (Kotlin/JS's floats are doubles, and its `toString`
 * prints all their digits). A number that is not finite is a word no parser takes, so the host refuses the icon.
 */
internal fun Float.shortText(): String {
  if (isNaN() || isInfinite()) return "NaN"
  val bits = abs(this).toBits()
  val size = abs(toDouble())
  if (size < 1e6) {
    for (p in decimals.indices) {
      val scaled = floor(size * decimals[p] + 0.5)
      if ((scaled / decimals[p]).toFloat().toBits() != bits) continue
      val digits = scaled.toLong().toString().padStart(p + 1, '0')
      val whole = digits.dropLast(p)
      val text = if (p == 0) digits else (if (whole == "0") "" else whole) + "." + digits.takeLast(p)
      return if (this < 0f && scaled != 0.0) "-$text" else text
    }
  }
  return toString()
}
