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
 * The guest mirror of `androidx.compose.ui.graphics.vector.PathParser`: SVG path text to [PathNode]s. It reads what Compose's
 * parser reads and to the same nodes (`OwnIconParityTest` compares the two on real and on broken text): separators may be left
 * out (`l-3-4`, `1.5.5`), a command letter need not be repeated, a number that does not complete a command is dropped, and an
 * unknown command is an [IllegalArgumentException]. `toPath` is not here: a guest's `Path` is a recorded one.
 */
public class PathParser {
  private val parsed = ArrayList<PathNode>()

  /** Forgets what was parsed. */
  public fun clear() {
    parsed.clear()
  }

  /** Parses [pathData] in place of what was parsed before. */
  public fun parsePathString(pathData: String): PathParser {
    parsed.clear()
    pathStringToNodes(pathData, parsed)
    return this
  }

  /** Adds the nodes of [pathData] to [nodes]. */
  public fun pathStringToNodes(pathData: String, nodes: ArrayList<PathNode> = ArrayList()): ArrayList<PathNode> {
    PathReader(pathData).readInto(nodes)
    return nodes
  }

  public fun addPathNodes(nodes: List<PathNode>): PathParser {
    parsed.addAll(nodes)
    return this
  }

  public fun toNodes(): List<PathNode> = parsed
}

private class PathReader(private val text: String) {
  private var index = 0
  private var end = text.length

  fun readInto(nodes: MutableList<PathNode>) {
    while (index < end && text[index] <= ' ') index++
    while (end > index && text[end - 1] <= ' ') end--
    while (index < end) {
      val command = nextCommand() ?: return
      val args = if (command == 'z' || command == 'Z') emptyList() else numbers(isArc = command == 'a' || command == 'A')
      nodes.addCommand(command, args)
    }
  }

  /** The next letter that is not an exponent's `e`; what stands before it is skipped. */
  private fun nextCommand(): Char? {
    while (index < end) {
      val c = text[index++]
      if ((c in 'a'..'z' || c in 'A'..'Z') && c != 'e' && c != 'E') return c
    }
    return null
  }

  private fun numbers(isArc: Boolean): List<Float> {
    val out = ArrayList<Float>()
    while (true) {
      skip { it <= ' ' }
      // An arc's two flags are one character each and may touch what follows (`a2 2 0 013 4`).
      val value = if (isArc && (out.size == 3 || out.size == 4)) flag() else number()
      if (value != null) out += value
      skip { it == ',' }
      if (value == null || index >= end) return out
    }
  }

  private inline fun skip(what: (Char) -> Boolean) {
    while (index < end && what(text[index])) index++
  }

  private fun flag(): Float? {
    if (index >= end) return null
    return when (text[index]) {
      '0' -> 0f.also { index++ }
      '1' -> 1f.also { index++ }
      else -> null
    }
  }

  private fun number(): Float? {
    if (index >= end) return null
    val start = index
    if (text[index] == '-') {
      index++
      if (index >= end || (text[index] !in '0'..'9' && text[index] != '.')) return null
    }
    val digits = index
    skip { it in '0'..'9' }
    var count = index - digits
    if (index < end && text[index] == '.') {
      index++
      val fraction = index
      skip { it in '0'..'9' }
      count += index - fraction
    }
    if (count == 0) return null
    val mantissa = text.substring(start, index)
    if (index >= end || (text[index] != 'e' && text[index] != 'E')) return mantissa.toFloat()
    index++
    val sign = if (index < end && (text[index] == '-' || text[index] == '+')) text[index++] else '+'
    val exponent = index
    skip { it in '0'..'9' }
    // An `e` with no digits after it is no exponent; more digits than any float has are cut.
    val power = text.substring(exponent, index).trimStart('0').take(4).ifEmpty { return mantissa.toFloat() }
    return "${mantissa}e${if (sign == '-') "-" else ""}$power".toFloat()
  }
}

private inline fun MutableList<PathNode>.each(args: List<Float>, size: Int, node: (Int) -> PathNode) {
  var i = 0
  while (i + size <= args.size) {
    add(node(i))
    i += size
  }
}

private fun MutableList<PathNode>.addCommand(command: Char, a: List<Float>) {
  when (command) {
    'z', 'Z' -> add(PathNode.Close)
    // The pairs after a move are lines, as in SVG.
    'm' -> each(a, 2) { if (it == 0) PathNode.RelativeMoveTo(a[0], a[1]) else PathNode.RelativeLineTo(a[it], a[it + 1]) }
    'M' -> each(a, 2) { if (it == 0) PathNode.MoveTo(a[0], a[1]) else PathNode.LineTo(a[it], a[it + 1]) }
    'l' -> each(a, 2) { PathNode.RelativeLineTo(a[it], a[it + 1]) }
    'L' -> each(a, 2) { PathNode.LineTo(a[it], a[it + 1]) }
    'h' -> each(a, 1) { PathNode.RelativeHorizontalTo(a[it]) }
    'H' -> each(a, 1) { PathNode.HorizontalTo(a[it]) }
    'v' -> each(a, 1) { PathNode.RelativeVerticalTo(a[it]) }
    'V' -> each(a, 1) { PathNode.VerticalTo(a[it]) }
    'c' -> each(a, 6) { PathNode.RelativeCurveTo(a[it], a[it + 1], a[it + 2], a[it + 3], a[it + 4], a[it + 5]) }
    'C' -> each(a, 6) { PathNode.CurveTo(a[it], a[it + 1], a[it + 2], a[it + 3], a[it + 4], a[it + 5]) }
    's' -> each(a, 4) { PathNode.RelativeReflectiveCurveTo(a[it], a[it + 1], a[it + 2], a[it + 3]) }
    'S' -> each(a, 4) { PathNode.ReflectiveCurveTo(a[it], a[it + 1], a[it + 2], a[it + 3]) }
    'q' -> each(a, 4) { PathNode.RelativeQuadTo(a[it], a[it + 1], a[it + 2], a[it + 3]) }
    'Q' -> each(a, 4) { PathNode.QuadTo(a[it], a[it + 1], a[it + 2], a[it + 3]) }
    't' -> each(a, 2) { PathNode.RelativeReflectiveQuadTo(a[it], a[it + 1]) }
    'T' -> each(a, 2) { PathNode.ReflectiveQuadTo(a[it], a[it + 1]) }
    'a' -> each(a, 7) { PathNode.RelativeArcTo(a[it], a[it + 1], a[it + 2], a[it + 3] != 0f, a[it + 4] != 0f, a[it + 5], a[it + 6]) }
    'A' -> each(a, 7) { PathNode.ArcTo(a[it], a[it + 1], a[it + 2], a[it + 3] != 0f, a[it + 4] != 0f, a[it + 5], a[it + 6]) }
    else -> throw IllegalArgumentException("Unknown command for: $command")
  }
}
