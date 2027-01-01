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
package dev.keliver.compose.wire

import dev.keliver.compose.animation.core.AnimatedRef
import dev.keliver.compose.animation.core.AnimatedRefCodec
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/**
 * docs/MOVING_DRAWINGS.md: how the numbers of a recorded drawing follow values the host moves. The form crosses inside the block's
 * JSON array as one command, `{"c":-52,"a":{"form":F}}`, after the still drawing's own commands, which it does not change:
 * ```
 * F      = {"v":1,"in":[INPUT, …],"parts":[PART, …]?}      // no parts: the still drawing, and the host starts its animations
 * INPUT  = {"anim":<animated-ref>,"t":"f"|"dp"|"c","to":<target>}   // a colour's target: its ARGB number
 *        | {"remote":{"obj":<string>,"cls":<int>,"m":<int>}}
 * PART   = {"when":[[SLOT,<from>|null,<below>|null], …]?,"do":[<command>, …]?,"out":[MOVE, …]?}
 * SLOT   = <input> | [<input>,<channel>]                    // a colour's channel: 0 alpha, 1 red, 2 green, 3 blue, each 0 to 1
 * MOVE   = {"at":[<path to a number>],"n":NUMBER}
 *        | {"at":[…],"argb":[NUMBER × 4]}                   // a colour: each channel 0 to 255
 *        | {"at":[…],"xy":[NUMBER × 2]}                     // a packed CornerRadius
 * NUMBER = <number>
 *        | {"i":SLOT,"f":CURVE}
 *        | {"i":SLOT,"j":SLOT,"a":CURVE,"b":CURVE,"g":CURVE}   // a(x) + (b(x) - a(x)) * g(y)
 * CURVE  = {"x":[<cut>, …]?,"p":[PIECE, …]}                 // piece n applies from cut n - 1, inclusive
 * PIECE  = [c] | [c,s]                                      // c + s * x
 *        | {"q":[c0,c1,c2,c3,x0,x1]}                        // a cubic in x - x0; beyond x0 and x1, its tangent there
 *        | {"s":[c,a,b,w,x0]}                               // c + a * sin(w * (x - x0)) + b * cos(w * (x - x0))
 * ```
 * The first part whose every `when` holds is drawn: its commands (`do`; absent, the still drawing's) with the numbers at each path
 * replaced. No part holds, or a number is not finite: the still drawing. The form is CLOSED: an unknown key, kind or version, a path
 * that does not lead to a number and cuts that do not increase are errors ([PerFrameFormException]); the host then draws the still
 * drawing and reports once. Only a host that declares `keliver.recordedDraw@2` is sent it.
 *
 * This grammar is final once released. A later one (`size` as an input, say) is a form with a NAME of its own, a command tag of its own
 * and the host feature `keliver.recordedDraw@3`: a new version of this form would raise the values level, and released hosts would skip
 * every bundle built with it (docs/COMPATIBILITY_RULES.md).
 *
 * @form recorded-draw v1
 */
@KeliverGeneratedApi
public object RecordedDrawForm {
  public const val VERSION: Int = 1

  /** The command tag that carries the form. Negative: no scope command has one ([PerFrameLayerForm.COMMAND_TAG] is -51). */
  public const val COMMAND_TAG: Int = -52

  public const val INPUT_COLOR: String = "c"

  /** Values one input takes in [CompiledRecordedDraw.at]: a colour's channels; a number is the first. */
  public const val SLOTS: Int = 4

  public const val MAX_INPUTS: Int = 16
  public const val MAX_PARTS: Int = 16
  public const val MAX_PIECES: Int = 512

  /** The most numbers one part moves: each is computed on every frame. */
  public const val MAX_MOVES: Int = 10_000

  /** The command [form] travels as. */
  public fun command(form: JsonElement): JsonElement =
    JsonObject(mapOf("c" to JsonPrimitive(COMMAND_TAG), "a" to JsonObject(mapOf("form" to form))))

  /** The form in [commands], or null: only the last command can carry one. */
  public fun formOf(commands: JsonArray): JsonElement? {
    val last = commands.lastOrNull() as? JsonObject ?: return null
    if ((last["c"] as? JsonPrimitive)?.content != COMMAND_TAG.toString()) return null
    return (last["a"] as? JsonObject)?.get("form")
  }

  /** [form] ready to draw, over the drawing at rest [still]. Throws [PerFrameFormException] for anything the grammar does not define. */
  public fun compile(form: JsonElement, still: JsonArray): CompiledRecordedDraw {
    val o = form as? JsonObject ?: refuse("it is not an object")
    o.only("v", "in", "parts")
    val v = (o["v"] as? JsonPrimitive)?.intOrNull ?: refuse("no version")
    if (v != VERSION) refuse("version $v (this host knows $VERSION)", PerFrameRefusal.UNKNOWN_VERSION)
    val inputs = o["in"].array("'in'", MAX_INPUTS).map(::input)
    if (inputs.isEmpty()) refuse("no input")
    val parts = o["parts"] ?: return CompiledRecordedDraw(inputs, emptyList())
    return CompiledRecordedDraw(inputs, parts(parts, BooleanArray(inputs.size) { inputs[it].isColor }, still))
  }

  /** A form's `parts`, for inputs of which [colors] says which are colours. The guest checks its own forms with it. */
  internal fun parts(json: JsonElement, colors: BooleanArray, still: JsonArray): List<DrawPart> =
    json.array("'parts'", MAX_PARTS).map { part(it, colors, still) }

  /** The guest's side: a form's JSON. */
  internal fun json(inputs: List<RecordedDrawInput>, parts: List<JsonElement>?): JsonElement = JsonObject(
    buildMap {
      put("v", JsonPrimitive(VERSION))
      put("in", JsonArray(inputs.map { it.json() }))
      if (parts != null) put("parts", JsonArray(parts))
    },
  )

  private fun input(json: JsonElement): RecordedDrawInput {
    val o = json as? JsonObject ?: refuse("an input is not an object")
    if ("remote" in o) return RecordedDrawInput(null, PerFrameForm.INPUT_FLOAT, 0f, 0, decodeRemoteInput(o, PerFrameForm.VERSION_REMOTE_INPUT))
    if ((o["t"] as? JsonPrimitive)?.content != INPUT_COLOR) {
      return decodeInput(json).let { RecordedDrawInput(it.ref, it.type, it.target, 0, null) }
    }
    o.only("anim", "t", "to")
    val ref = try {
      AnimatedRefCodec.fromJson(o["anim"] as JsonObject)
    } catch (e: Exception) {
      refuse("an input's 'anim' is not an animated reference")
    }
    val argb = (o["to"] as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull?.takeIf { it in 0..0xFFFFFFFFL } ?: refuse("a colour's target is not an ARGB number")
    return RecordedDrawInput(ref, INPUT_COLOR, 0f, argb.toInt(), null)
  }

  private fun RecordedDrawInput.json(): JsonElement = when {
    remote != null -> remoteInputJson(remote)
    isColor -> JsonObject(
      mapOf("anim" to AnimatedRefCodec.toJson(ref!!), "t" to JsonPrimitive(INPUT_COLOR), "to" to JsonPrimitive(color.toLong() and 0xFFFFFFFFL)),
    )
    else -> animatedInputJson(PerFrameInput(ref!!, type, target))
  }

  private fun part(json: JsonElement, colors: BooleanArray, still: JsonArray): DrawPart {
    val o = json as? JsonObject ?: refuse("a part is not an object")
    o.only("when", "do", "out")
    val whens = o["when"]?.array("'when'", MAX_INPUTS * SLOTS).orEmpty()
    val slots = IntArray(whens.size)
    val from = FloatArray(whens.size)
    val below = FloatArray(whens.size)
    whens.forEachIndexed { n, w ->
      val a = w.array("a 'when'", 3)
      if (a.size != 3) refuse("a 'when' has ${a.size} entries")
      slots[n] = slot(a[0], colors)
      from[n] = if (a[1] is JsonNull) Float.NEGATIVE_INFINITY else a[1].single()
      below[n] = if (a[2] is JsonNull) Float.POSITIVE_INFINITY else a[2].single()
    }
    val tree = MovingTree(o["do"]?.array("'do'", WireDepth.MAX_COMMANDS) ?: still)
    for (m in o["out"]?.array("'out'", MAX_MOVES).orEmpty()) move(m, colors, tree)
    return DrawPart(slots, from, below, tree)
  }

  private fun move(json: JsonElement, colors: BooleanArray, tree: MovingTree) {
    val o = json as? JsonObject ?: refuse("a move is not an object")
    val kind = MOVES.keys.firstOrNull { it in o } ?: refuse("a move of an unknown kind (${o.keys})", PerFrameRefusal.UNKNOWN_PART)
    o.only("at", kind)
    val numbers = if (kind == "n") {
      listOf(number(o.getValue(kind), colors))
    } else {
      o[kind].array("'$kind'", SLOTS).map { number(it, colors) }
    }
    if (numbers.size != MOVES.getValue(kind)) refuse("'$kind' has ${numbers.size} numbers")
    tree.move(o["at"].array("a path", WireDepth.MAX), numbers)
  }

  private val MOVES = mapOf("n" to 1, "argb" to 4, "xy" to 2)

  private fun number(json: JsonElement, colors: BooleanArray): MovingNumber {
    if (json is JsonPrimitive) return MovingNumber.Fixed(json.double())
    val o = json as? JsonObject ?: refuse("a number is neither a number nor an object")
    if ("j" !in o) {
      o.only("i", "f")
      return MovingNumber.One(slot(o["i"], colors), curve(o["f"]))
    }
    o.only("i", "j", "a", "b", "g")
    return MovingNumber.Two(slot(o["i"], colors), slot(o["j"], colors), curve(o["a"]), curve(o["b"]), curve(o["g"]))
  }

  /** `input * SLOTS + channel`. */
  private fun slot(json: JsonElement?, colors: BooleanArray): Int {
    val at = (if (json is JsonArray) json.toList() else listOf(json)).map { (it as? JsonPrimitive)?.takeIf { p -> !p.isString }?.intOrNull ?: refuse("a slot is not an integer") }
    val input = at.firstOrNull() ?: refuse("an empty slot")
    if (input !in colors.indices) refuse("input $input of ${colors.size}")
    if (at.size != (if (colors[input]) 2 else 1)) refuse("input $input ${if (colors[input]) "is a colour and needs" else "is a number and has no"} channel")
    val channel = at.getOrElse(1) { 0 }
    if (channel !in 0 until SLOTS) refuse("channel $channel")
    return input * SLOTS + channel
  }

  private fun curve(json: JsonElement?): Curve {
    val o = json as? JsonObject ?: refuse("a curve is not an object")
    o.only("x", "p")
    val pieces = o["p"].array("a curve's pieces", MAX_PIECES)
    val cuts = o["x"]?.array("a curve's cuts", MAX_PIECES).orEmpty()
    if (cuts.size != pieces.size - 1) refuse("${cuts.size} cuts for ${pieces.size} pieces")
    val x = FloatArray(cuts.size) { cuts[it].single() }
    for (i in 1 until x.size) if (x[i] <= x[i - 1]) refuse("a curve's cuts do not increase")
    return Curve(x, pieces.map(::piece))
  }

  private fun piece(json: JsonElement): DoubleArray {
    if (json is JsonArray) {
      if (json.size !in 1..2) refuse("a straight piece has ${json.size} numbers")
      return DoubleArray(json.size) { json[it].double() }
    }
    val o = json as? JsonObject ?: refuse("a piece is neither an array nor an object")
    val kind = PIECES.keys.firstOrNull { it in o } ?: refuse("a piece of an unknown kind (${o.keys})", PerFrameRefusal.UNKNOWN_PART)
    o.only(kind)
    val a = o[kind].array("'$kind'", 6)
    if (a.size != PIECES.getValue(kind)) refuse("'$kind' has ${a.size} numbers")
    return DoubleArray(a.size) { a[it].double() }
  }

  private val PIECES = mapOf("q" to Curve.CUBIC, "s" to Curve.SINE)

  private fun JsonElement?.array(what: String, most: Int): JsonArray {
    val a = this as? JsonArray ?: refuse("$what is not an array")
    if (a.size > most) refuse("$what has ${a.size} entries (at most $most)")
    return a
  }

  private fun JsonElement.double(): Double {
    val p = this as? JsonPrimitive
    if (p == null || p.isString) refuse("a value is not a number")
    val d = p.doubleOrNull ?: refuse("a value is not a number")
    if (!d.isFinite()) refuse("a value is not finite")
    return d
  }

  /** A real `Float`: a cut is compared with the value the host moves, which is one. */
  private fun JsonElement.single(): Float {
    val f = Float.fromBits(double().toFloat().toRawBits())
    if (!f.isFinite()) refuse("a value is not finite")
    return f
  }

  private fun JsonObject.only(vararg allowed: String) {
    for (k in keys) if (k !in allowed) refuse("an unknown key '$k'", PerFrameRefusal.UNKNOWN_PART)
  }

  internal fun refuse(message: String, reason: String = PerFrameRefusal.MALFORMED): Nothing =
    throw PerFrameFormException("Keliver: a recorded drawing's form this host cannot evaluate: $message", reason)
}

/** A value a drawing follows: an animation the host runs for [ref] towards [target] ([color] for a colour), or a [remote] object's field. */
@KeliverGeneratedApi
public class RecordedDrawInput(
  public val ref: AnimatedRef?,
  /** [PerFrameForm.INPUT_FLOAT], [PerFrameForm.INPUT_DP] or [RecordedDrawForm.INPUT_COLOR]. */
  public val type: String,
  public val target: Float,
  public val color: Int,
  public val remote: PerFrameRemoteInput?,
) {
  public val isColor: Boolean get() = type == RecordedDrawForm.INPUT_COLOR
}

/** A decoded form. It keeps the drawing it made last, so one drawing's instance belongs to one place. */
@KeliverGeneratedApi
public class CompiledRecordedDraw internal constructor(public val inputs: List<RecordedDrawInput>, private val parts: List<DrawPart>) {
  /** Whether anything moves; if not, the still drawing is right at every value. */
  public val moves: Boolean get() = parts.isNotEmpty()

  /**
   * The commands for [values] ([RecordedDrawForm.SLOTS] for each input), or null: the still drawing. The array is the form's own: the
   * next call changes the numbers in it.
   */
  public fun at(values: FloatArray): JsonArray? {
    for (v in values) if (!v.isFinite()) return null
    if (atRest(values)) return null
    for (p in parts) if (p.holds(values)) return p.tree.at(values)
    return null
  }

  /** Every animation has arrived: the still drawing is the block's own, to the last digit. */
  private fun atRest(values: FloatArray): Boolean {
    if (inputs.isEmpty()) return false
    for (n in inputs.indices) {
      val input = inputs[n]
      val at = n * RecordedDrawForm.SLOTS
      if (input.remote != null) return false
      if (input.isColor) {
        for (c in 0 until RecordedDrawForm.SLOTS) if ((values[at + c] * 255).roundToInt() != (input.color ushr (24 - 8 * c)) and 0xFF) return false
      } else if (values[at] != input.target) {
        return false
      }
    }
    return true
  }
}

internal class DrawPart(private val slots: IntArray, private val from: FloatArray, private val below: FloatArray, val tree: MovingTree) {
  fun holds(values: FloatArray): Boolean {
    for (i in slots.indices) {
      val v = values[slots[i]]
      if (v < from[i] || v >= below[i]) return false
    }
    return true
  }
}

/**
 * [commands] with some numbers that change. Only the arrays and objects on the way to such a number are copied, once; a frame then puts
 * a new number where the old one was, and the replay reads the same objects. Only a command around a changed number is a new object: the
 * replay remembers by identity a command that it could not decode, and with other numbers that command may be right.
 */
internal class MovingTree(commands: JsonArray) {
  /** An array or object that is changed in place, at [at] of [parent]. */
  private class Holder(source: JsonElement, private val parent: Holder?, private val at: Any) {
    val list: ArrayList<JsonElement>? = (source as? JsonArray)?.let { ArrayList(it) }
    val map: LinkedHashMap<String, JsonElement>? = (source as? JsonObject)?.let { LinkedHashMap(it) }
    val json: JsonElement = if (list != null) JsonArray(list) else JsonObject(map!!)
    val opened = HashMap<Any, Holder>()
    private var renewed = 0

    /** Puts a new object over the same entries in place of every command from here outwards, once in a [frame]. */
    fun renew(frame: Int) {
      var h: Holder? = this
      while (h != null && h.renewed != frame) {
        h.renewed = frame
        if (h.parent != null && h.map != null && "c" in h.map) h.parent.set(h.at, JsonObject(h.map))
        h = h.parent
      }
    }

    fun get(key: Any): JsonElement? = if (key is Int) list?.getOrNull(key) else map?.get(key)
    fun set(key: Any, value: JsonElement) {
      if (key is Int) list!![key] = value else map!![key as String] = value
    }
  }

  private class Move(val holder: Holder, val key: Any, val numbers: List<MovingNumber>) {
    val now = FloatArray(numbers.size) { Float.NaN }
  }

  private val root = Holder(commands, null, 0)
  private val moves = ArrayList<Move>()
  private var frame = 0

  fun move(path: JsonArray, numbers: List<MovingNumber>) {
    if (path.isEmpty()) RecordedDrawForm.refuse("an empty path")
    var holder = root
    path.forEachIndexed { n, step ->
      val p = step as? JsonPrimitive ?: RecordedDrawForm.refuse("a path has a step that is neither a name nor an index")
      val key: Any = if (p.isString) p.content else p.intOrNull ?: RecordedDrawForm.refuse("a path has a step that is neither a name nor an index")
      val child = holder.get(key) ?: RecordedDrawForm.refuse("a path that leads nowhere")
      if (n == path.lastIndex) {
        if (child !is JsonPrimitive || child.isString || child.doubleOrNull == null) RecordedDrawForm.refuse("a path that does not lead to a number")
        moves += Move(holder, key, numbers)
      } else {
        if (child is JsonPrimitive) RecordedDrawForm.refuse("a path that leads nowhere")
        val from = holder
        holder = from.opened.getOrPut(key) { Holder(child, from, key).also { from.set(key, it.json) } }
      }
    }
  }

  /** The commands at [values], or null when a number is not finite there. */
  fun at(values: FloatArray): JsonArray? {
    frame++
    for (m in moves) {
      var changed = false
      for (i in m.numbers.indices) {
        val before = m.now[i]
        // Read back from the array: on Kotlin/JS only that makes it a real `Float`, which overflows to infinity.
        m.now[i] = m.numbers[i].at(values).toFloat()
        val v = m.now[i]
        if (!v.isFinite()) {
          m.now.fill(Float.NaN)
          return null
        }
        if (v != before) changed = true
      }
      if (changed) {
        m.holder.set(m.key, literal(m.now))
        m.holder.renew(frame)
      }
    }
    return root.json as JsonArray
  }

  private fun literal(v: FloatArray): JsonPrimitive = when (v.size) {
    1 -> JsonPrimitive(v[0].toCompact())
    2 -> JsonPrimitive((v[0].toRawBits().toLong() shl 32) or (v[1].toRawBits().toLong() and 0xFFFFFFFFL))
    else -> {
      var argb = 0L
      for (c in v) argb = (argb shl 8) or c.roundToInt().coerceIn(0, 255).toLong()
      JsonPrimitive(argb)
    }
  }
}

internal sealed class MovingNumber {
  abstract fun at(values: FloatArray): Double

  class Fixed(private val value: Double) : MovingNumber() {
    override fun at(values: FloatArray): Double = value
  }

  class One(private val slot: Int, private val f: Curve) : MovingNumber() {
    override fun at(values: FloatArray): Double = f.at(values[slot])
  }

  class Two(private val i: Int, private val j: Int, private val a: Curve, private val b: Curve, private val g: Curve) : MovingNumber() {
    override fun at(values: FloatArray): Double {
      val from = a.at(values[i])
      return from + (b.at(values[i]) - from) * g.at(values[j])
    }
  }
}

/** A function of one value in pieces. A piece's kind is how many numbers it has. */
internal class Curve(private val cuts: FloatArray, private val pieces: List<DoubleArray>) {
  fun at(x: Float): Double {
    var low = 0
    var high = cuts.size
    while (low < high) {
      val middle = (low + high) / 2
      if (x >= cuts[middle]) low = middle + 1 else high = middle
    }
    return value(pieces[low], x.toDouble())
  }

  companion object {
    const val CUBIC = 6
    const val SINE = 5

    fun value(p: DoubleArray, x: Double): Double = when (p.size) {
      1 -> p[0]
      2 -> p[0] + p[1] * x
      SINE -> (p[3] * (x - p[4])).let { p[0] + p[1] * sin(it) + p[2] * cos(it) }
      else -> {
        val end = x.coerceIn(minOf(p[4], p[5]), maxOf(p[4], p[5]))
        val t = end - p[4]
        val y = p[0] + t * (p[1] + t * (p[2] + t * p[3]))
        if (x == end) y else y + (x - end) * (p[1] + t * (2 * p[2] + t * 3 * p[3]))
      }
    }
  }
}
