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
package dev.keliver.portal.compose.render

import androidx.compose.ui.geometry.Offset
import dev.keliver.compose.ui.graphics.Brush
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.ColorRefs
import dev.keliver.compose.ui.graphics.SolidColor
import dev.keliver.compose.ui.graphics.TileMode

/**
 * Review of #576: portal-ingest keeps a static `Brush` argument as written (`{"code":"Brush.horizontalGradient(listOf(Color(0xFF3366CC), …))"}`,
 * not evaluated). The canvas reads that text here and builds the guest's own [Brush] from it, through the same factories a screen calls, so the
 * wire it sends is the compiled sample's. Read: `SolidColor(c)` and `Brush.linearGradient`/`horizontalGradient`/`verticalGradient`/
 * `radialGradient`/`sweepGradient`, with their `colors` (`listOf(…)`) and `colorStops` (`0f to Color.Red, …`) forms; the arguments `start`, `end`,
 * `startX`, `endX`, `startY`, `endY`, `center`, `radius` and `tileMode`, positional or named; colours `Color(0xFF…)`, `Color(<Int>)`, `Color.Red`
 * and the other constants, `MaterialTheme.colorScheme.x`, `LocalContentColor.current`, each with `.copy(alpha = …)`; `Offset(x, y)`, `Offset.Zero`,
 * `Offset.Infinite`, `Offset.Unspecified`; `Float.POSITIVE_INFINITY`; `TileMode.X`. Anything else is refused with its text, so the canvas reports it.
 */
internal object BrushSource {
  /** The guest brush [code] writes, or an [IllegalArgumentException] naming what is not read. */
  fun read(code: String): Brush {
    val parser = Parser(tokens(code))
    val node = parser.expression()
    require(parser.atEnd()) { "unexpected `${parser.peek()}` after the brush" }
    return brush(node)
  }

  private sealed interface Node {
    class Num(val text: String) : Node
    class Name(val receiver: Node?, val name: String) : Node
    class Call(val receiver: Node?, val name: String, val args: List<Arg>) : Node
    class Pair(val left: Node, val right: Node) : Node
    class Neg(val of: Node) : Node
  }

  private class Arg(val name: String?, val value: Node)

  private fun tokens(s: String): List<String> {
    val out = mutableListOf<String>()
    var i = 0
    while (i < s.length) {
      val c = s[i]
      when {
        c.isWhitespace() -> i++
        c.isDigit() -> {
          val m = NUMBER.matchAt(s, i) ?: throw IllegalArgumentException("a number at `${s.substring(i).take(12)}`")
          out += m.value
          i += m.value.length
        }
        c.isLetter() || c == '_' -> {
          var j = i
          while (j < s.length && (s[j].isLetterOrDigit() || s[j] == '_')) j++
          out += s.substring(i, j)
          i = j
        }
        c in "(),.=-" -> {
          out += c.toString()
          i++
        }
        else -> throw IllegalArgumentException("`$c` is not read in a brush")
      }
    }
    return out
  }

  private class Parser(private val t: List<String>) {
    private var i = 0

    fun atEnd() = i >= t.size
    fun peek(): String = t.getOrElse(i) { "end" }
    private fun next(): String = t.getOrElse(i++) { throw IllegalArgumentException("the brush ends early") }
    private fun expect(s: String) = require(next() == s) { "expected `$s`" }

    fun expression(): Node {
      val left = unary()
      if (peek() == "to") {
        i++
        return Node.Pair(left, unary())
      }
      return left
    }

    private fun unary(): Node {
      if (peek() == "-") {
        i++
        return Node.Neg(unary())
      }
      val first = next()
      var node: Node = if (first[0].isDigit()) Node.Num(first) else postfixName(null, first)
      while (peek() == ".") {
        i++
        node = postfixName(node, next())
      }
      return node
    }

    private fun postfixName(receiver: Node?, name: String): Node {
      require(name[0].isLetter() || name[0] == '_') { "`$name` is not a name" }
      if (peek() != "(") return Node.Name(receiver, name)
      i++
      val args = mutableListOf<Arg>()
      while (peek() != ")") {
        val named = i + 1 < t.size && t[i + 1] == "=" && t[i][0].isLetter()
        val label = if (named) t[i].also { i += 2 } else null
        args += Arg(label, expression())
        if (peek() == ",") i++ else break
      }
      expect(")")
      return Node.Call(receiver, name, args)
    }
  }

  private val NUMBER = Regex("""0[xX][0-9a-fA-F_]+[uU]?[lL]?|\d+(\.\d+)?([eE][-+]?\d+)?[fF]?""")

  /** `a.b.c` as `[a, b, c]` when [n] is a chain of plain names. */
  private fun path(n: Node): List<String>? {
    if (n !is Node.Name) return null
    val r = n.receiver ?: return listOf(n.name)
    return path(r)?.plus(n.name)
  }

  private fun float(n: Node): Float = when {
    n is Node.Neg -> -float(n.of)
    n is Node.Num && !n.text.startsWith("0x", ignoreCase = true) -> n.text.trimEnd('f', 'F').toFloat()
    path(n) == listOf("Float", "POSITIVE_INFINITY") -> Float.POSITIVE_INFINITY
    else -> throw IllegalArgumentException("a Float literal is expected")
  }

  private fun color(n: Node): Color {
    path(n)?.let { p ->
      if (p.size == 2 && p[0] == "Color") return COLORS[p[1]] ?: throw IllegalArgumentException("`Color.${p[1]}` is not a colour constant")
      if (p == listOf("LocalContentColor", "current")) return Color.reference("LocalContentColor")
      if (p.size == 3 && p[0] == "MaterialTheme" && p[1] == "colorScheme") {
        return "colorScheme.${p[2]}".takeIf { it in ColorRefs.names }?.let { Color.reference(it) } ?: throw IllegalArgumentException("`${p.joinToString(".")}` is not a theme colour")
      }
      throw IllegalArgumentException("`${p.joinToString(".")}` is not a colour")
    }
    if (n is Node.Call && n.receiver == null && n.name == "Color" && n.args.size == 1 && n.args[0].name == null) {
      val arg = n.args[0].value
      val negative = arg is Node.Neg
      val v = (if (arg is Node.Neg) arg.of else arg) as? Node.Num ?: throw IllegalArgumentException("Color(…) takes a literal")
      if (v.text.startsWith("0x", ignoreCase = true) && !negative) {
        return Color(v.text.drop(2).trimEnd('l', 'L', 'u', 'U').replace("_", "").toLong(16))
      }
      // `Color(-65536)`: the Int form, as ingest's colour reader takes it.
      return Color((if (negative) "-" + v.text else v.text).toInt().toLong() and 0xFFFFFFFFL)
    }
    if (n is Node.Call && n.receiver != null && n.name == "copy" && n.args.size == 1 && n.args[0].name == "alpha") {
      return color(n.receiver).copy(alpha = float(n.args[0].value))
    }
    throw IllegalArgumentException("a colour is expected")
  }

  private fun offset(n: Node): Offset {
    when (path(n)) {
      listOf("Offset", "Zero") -> return Offset.Zero
      listOf("Offset", "Infinite") -> return Offset.Infinite
      listOf("Offset", "Unspecified") -> return Offset.Unspecified
    }
    if (n is Node.Call && n.receiver == null && n.name == "Offset" && n.args.size == 2) {
      val given = bind(n.args, listOf("x", "y"))
      return Offset(float(given.getValue("x")), float(given.getValue("y")))
    }
    throw IllegalArgumentException("an Offset is expected")
  }

  /** [args] by parameter name: a named argument is the parameter it names, a positional one the parameter at its place (Kotlin's rule). */
  private fun bind(args: List<Arg>, order: List<String>): Map<String, Node> {
    val given = mutableMapOf<String, Node>()
    args.forEachIndexed { position, a ->
      val name = a.name ?: order.getOrNull(position) ?: throw IllegalArgumentException("too many arguments")
      require(name in order && name !in given) { "`$name` is not a parameter here" }
      given[name] = a.value
    }
    return given
  }

  private fun tileMode(n: Node): TileMode = when (path(n)) {
    listOf("TileMode", "Clamp") -> TileMode.Clamp
    listOf("TileMode", "Repeated") -> TileMode.Repeated
    listOf("TileMode", "Mirror") -> TileMode.Mirror
    listOf("TileMode", "Decal") -> TileMode.Decal
    else -> throw IllegalArgumentException("a TileMode is expected")
  }

  private fun colors(n: Node): List<Color> {
    require(n is Node.Call && n.receiver == null && n.name == "listOf") { "a `listOf(colours)` is expected" }
    return n.args.map { color(it.value) }
  }

  private fun brush(n: Node): Brush {
    require(n is Node.Call) { "a Brush factory call is expected" }
    if (n.receiver == null && n.name == "SolidColor" && n.args.size == 1) return SolidColor(color(n.args[0].value))
    require(n.receiver != null && path(n.receiver) == listOf("Brush") && n.name.endsWith("Gradient")) { "`${n.name}` is not read" }
    // The stops (`0f to Color.Red, …`) come first and are the vararg; otherwise the first argument is the colours.
    val stops = n.args.takeWhile { it.name == null && it.value is Node.Pair }.map { it.value as Node.Pair }
    val rest = n.args.drop(stops.size)
    val kind = n.name.removeSuffix("Gradient")
    val order = when (kind) {
      "linear" -> listOf("colors", "start", "end", "tileMode")
      "horizontal" -> listOf("colors", "startX", "endX", "tileMode")
      "vertical" -> listOf("colors", "startY", "endY", "tileMode")
      "radial" -> listOf("colors", "center", "radius", "tileMode")
      "sweep" -> listOf("colors", "center")
      else -> throw IllegalArgumentException("`${n.name}` is not read")
    }.let { if (stops.isNotEmpty()) it.drop(1) else it }
    val given = bind(rest, order)
    val cs = if (stops.isNotEmpty()) stops.map { color(it.right) } else colors(given["colors"] ?: throw IllegalArgumentException("the colours are missing"))
    fun f(name: String, default: Float) = given[name]?.let(::float) ?: default
    val tile = given["tileMode"]?.let(::tileMode) ?: TileMode.Clamp
    val pairs = stops.map { float(it.left) to color(it.right) }.toTypedArray()
    val inf = Float.POSITIVE_INFINITY
    return when (kind) {
      "linear" -> {
        val s = given["start"]?.let(::offset) ?: Offset.Zero
        val e = given["end"]?.let(::offset) ?: Offset.Infinite
        if (stops.isEmpty()) Brush.linearGradient(cs, s, e, tile) else Brush.linearGradient(*pairs, start = s, end = e, tileMode = tile)
      }
      "horizontal" -> if (stops.isEmpty()) Brush.horizontalGradient(cs, f("startX", 0f), f("endX", inf), tile) else Brush.horizontalGradient(*pairs, startX = f("startX", 0f), endX = f("endX", inf), tileMode = tile)
      "vertical" -> if (stops.isEmpty()) Brush.verticalGradient(cs, f("startY", 0f), f("endY", inf), tile) else Brush.verticalGradient(*pairs, startY = f("startY", 0f), endY = f("endY", inf), tileMode = tile)
      "radial" -> {
        val c = given["center"]?.let(::offset) ?: Offset.Unspecified
        if (stops.isEmpty()) Brush.radialGradient(cs, c, f("radius", inf), tile) else Brush.radialGradient(*pairs, center = c, radius = f("radius", inf), tileMode = tile)
      }
      else -> {
        val c = given["center"]?.let(::offset) ?: Offset.Unspecified
        if (stops.isEmpty()) Brush.sweepGradient(cs, c) else Brush.sweepGradient(*pairs, center = c)
      }
    }
  }

  private val COLORS: Map<String, Color> = mapOf(
    "Black" to Color.Black,
    "DarkGray" to Color.DarkGray,
    "Gray" to Color.Gray,
    "LightGray" to Color.LightGray,
    "White" to Color.White,
    "Red" to Color.Red,
    "Green" to Color.Green,
    "Blue" to Color.Blue,
    "Yellow" to Color.Yellow,
    "Cyan" to Color.Cyan,
    "Magenta" to Color.Magenta,
    "Transparent" to Color.Transparent,
    "Unspecified" to Color.Unspecified,
  )
}
